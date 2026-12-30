package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.BusinessException;
import com.bookstore.dto.AiConversationDtos.ConversationDetail;
import com.bookstore.dto.AiConversationDtos.ConversationSummary;
import com.bookstore.dto.AiConversationDtos.MessageView;
import com.bookstore.dto.AiRequests.ChatRequest;
import com.bookstore.dto.AiRequests.ChatResponse;
import com.bookstore.dto.AiRequests.StreamChatRequest;
import com.bookstore.security.AiChatRateLimitService;
import com.bookstore.security.AuthService;
import com.bookstore.security.AuthSession;
import com.bookstore.service.AiChatService;
import com.bookstore.service.AiConversationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/ai")
public class AiController {
    private static final Logger log = LoggerFactory.getLogger(AiController.class);
    private static final long STREAM_TIMEOUT_MILLIS = 120_000L;

    private final AiChatService aiChatService;
    private final AiChatRateLimitService rateLimit;
    private final AuthService authService;
    private final AiConversationService conversationService;
    private final TaskExecutor aiStreamExecutor;

    public AiController(AiChatService aiChatService,
                        AiChatRateLimitService rateLimit,
                        AuthService authService,
                        AiConversationService conversationService,
                        @Qualifier("aiStreamExecutor") TaskExecutor aiStreamExecutor) {
        this.aiChatService = aiChatService;
        this.rateLimit = rateLimit;
        this.authService = authService;
        this.conversationService = conversationService;
        this.aiStreamExecutor = aiStreamExecutor;
    }

    /** 旧同步接口保留：小窗/第三方调用不传新字段时行为完全不变。 */
    @PostMapping("/chat")
    public ApiResponse<ChatResponse> chat(@Valid @RequestBody ChatRequest request,
                                          HttpServletRequest httpRequest) {
        // 公开接口先限流再干活：超限直接 429，不查知识库、不调用大模型烧额度。
        rateLimit.checkAllowed(rateLimit.resolveClientIp(httpRequest));
        return ApiResponse.ok(aiChatService.chat(request.message()));
    }

    /**
     * SSE 流式问答：先落用户消息与会话，随后在专用线程池中逐块发送 delta，
     * 结束时发送 done（含来源书目/FAQ/试读与助手消息 id），失败发送 error。
     * event 数据为 JSON，前端用 fetch + ReadableStream 解析（POST 请求不能使用 EventSource）。
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamChat(@Valid @RequestBody StreamChatRequest request, HttpServletRequest httpRequest) {
        rateLimit.checkAllowed(rateLimit.resolveClientIp(httpRequest));
        AuthSession session = optionalSession(httpRequest);
        String ownerKey = conversationService.ownerKey(session, request.guestId());
        ConversationSummary conversation = conversationService.findOrCreate(
                ownerKey, request.conversationId(), request.message());
        List<AiChatService.ChatTurn> history = conversationService.recentTurns(conversation.id());
        conversationService.appendUserMessage(conversation.id(), request.message());

        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MILLIS);
        AtomicBoolean closed = new AtomicBoolean(false);
        emitter.onCompletion(() -> closed.set(true));
        emitter.onTimeout(() -> closed.set(true));
        emitter.onError(e -> closed.set(true));
        if (!sendEvent(emitter, closed, "meta",
                Map.of("conversationId", conversation.id(), "title", conversation.title(),
                        "createdAt", conversation.createdAt()))) {
            return emitter;
        }
        try {
            aiStreamExecutor.execute(() -> runStream(emitter, closed, conversation.id(),
                    request.message(), history));
        } catch (RejectedExecutionException e) {
            sendEvent(emitter, closed, "error", Map.of("message", "当前提问人数较多，请稍后再试"));
            emitter.complete();
        }
        return emitter;
    }

    private void runStream(SseEmitter emitter, AtomicBoolean closed, String conversationId,
                           String message, List<AiChatService.ChatTurn> history) {
        try {
            ChatResponse response = aiChatService.streamChat(message, history, chunk -> {
                if (!sendEvent(emitter, closed, "delta", Map.of("text", chunk))) {
                    throw new IllegalStateException("SSE connection closed");
                }
            });
            MessageView saved = conversationService.appendAssistantMessage(
                    conversationId, response.answer(), response.mode(), response);
            Map<String, Object> done = new LinkedHashMap<>();
            done.put("conversationId", conversationId);
            done.put("messageId", saved.id());
            done.put("answer", response.answer());
            done.put("mode", response.mode());
            done.put("query", response.query());
            done.put("books", response.books());
            done.put("faqs", response.faqs());
            done.put("recommendations", response.recommendations());
            done.put("previews", response.previews());
            done.put("createdAt", saved.createdAt());
            sendEvent(emitter, closed, "done", done);
            emitter.complete();
        } catch (Exception e) {
            log.warn("AI 流式回答失败：conversationId={}, error={}", conversationId, e.toString());
            String text = e instanceof BusinessException ? e.getMessage()
                    : "助手暂时没能回复，请稍后再试一次，或换个问法重新发送。";
            sendEvent(emitter, closed, "error", Map.of("message", text));
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // 连接可能已被客户端取消；complete 失败无需再处理。
            }
        }
    }

    private boolean sendEvent(SseEmitter emitter, AtomicBoolean closed, String event, Object data) {
        if (closed.get()) return false;
        try {
            emitter.send(SseEmitter.event().name(event).data(data));
            return true;
        } catch (IOException | IllegalStateException e) {
            closed.set(true);
            return false;
        }
    }

    @GetMapping("/conversations")
    public ApiResponse<List<ConversationSummary>> conversations(
            @RequestParam(required = false) String guestId, HttpServletRequest httpRequest) {
        String ownerKey = conversationService.ownerKey(optionalSession(httpRequest), guestId);
        return ApiResponse.ok(conversationService.listConversations(ownerKey));
    }

    @GetMapping("/conversations/{id}")
    public ApiResponse<ConversationDetail> conversation(
            @PathVariable String id,
            @RequestParam(required = false) String guestId, HttpServletRequest httpRequest) {
        String ownerKey = conversationService.ownerKey(optionalSession(httpRequest), guestId);
        return ApiResponse.ok(conversationService.getConversation(ownerKey, id));
    }

    @DeleteMapping("/conversations/{id}")
    public ApiResponse<Void> deleteConversation(
            @PathVariable String id,
            @RequestParam(required = false) String guestId, HttpServletRequest httpRequest) {
        String ownerKey = conversationService.ownerKey(optionalSession(httpRequest), guestId);
        conversationService.deleteConversation(ownerKey, id);
        return ApiResponse.ok("对话已删除", null);
    }

    /**
     * 可选登录态：没有 Authorization 头时返回 null（匿名访客）；带了头但令牌无效/过期则 401，
     * 让前端走刷新/重新登录，而不是把登录用户悄悄当成新访客、丢失历史会话。
     */
    private AuthSession optionalSession(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || header.isBlank()) return null;
        if (!header.startsWith("Bearer ")) {
            throw BusinessException.unauthorized("登录已失效，请重新登录");
        }
        String token = header.substring(7).trim();
        AuthSession session = authService.authenticate(token);
        if (session == null) {
            throw BusinessException.unauthorized("登录已失效，请重新登录");
        }
        return session;
    }
}
