package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.AiConversationEntity;
import com.bookstore.domain.AiMessageEntity;
import com.bookstore.dto.AiConversationDtos.ConversationDetail;
import com.bookstore.dto.AiConversationDtos.ConversationSummary;
import com.bookstore.dto.AiConversationDtos.MessageMeta;
import com.bookstore.dto.AiConversationDtos.MessageView;
import com.bookstore.dto.AiRequests.ChatResponse;
import com.bookstore.repository.AiConversationRepository;
import com.bookstore.repository.AiMessageRepository;
import com.bookstore.security.AuthSession;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 大对话页的会话与消息持久化。归属键：
 * 登录用户 = "user:<userId>"（只由 JWT 解析），匿名访客 = "guest:<guestId>"
 * （前端生成的随机标识，格式受限）。所有读取/删除都带 ownerKey 条件，不能越权访问他人对话。
 */
@Service
public class AiConversationService {
    private static final Logger log = LoggerFactory.getLogger(AiConversationService.class);
    private static final Pattern GUEST_ID = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    private static final int MAX_CONVERSATIONS = 50;
    private static final int HISTORY_LIMIT = 8;

    private final AiConversationRepository conversationRepository;
    private final AiMessageRepository messageRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AiConversationService(AiConversationRepository conversationRepository,
                                 AiMessageRepository messageRepository,
                                 ObjectMapper objectMapper, Clock clock) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** 后端统一解析会话归属：已登录永远以 JWT 用户为准，忽略前端传入的 guestId。 */
    public String ownerKey(AuthSession session, String guestId) {
        if (session != null) {
            return "user:" + session.userId();
        }
        if (guestId == null || !GUEST_ID.matcher(guestId.trim()).matches()) {
            throw BusinessException.badRequest("缺少有效的访客标识，请刷新页面后重试");
        }
        return "guest:" + guestId.trim();
    }

    @Transactional(readOnly = true)
    public List<ConversationSummary> listConversations(String ownerKey) {
        return conversationRepository
                .findByOwnerKeyOrderByUpdatedAtDesc(ownerKey, PageRequest.of(0, MAX_CONVERSATIONS))
                .stream().map(this::toSummary).toList();
    }

    @Transactional(readOnly = true)
    public ConversationDetail getConversation(String ownerKey, String conversationId) {
        AiConversationEntity conversation = requireOwned(ownerKey, conversationId);
        List<MessageView> messages = messageRepository
                .findByConversationIdOrderByCreatedAtAscIdAsc(conversation.getId())
                .stream().map(this::toMessageView).toList();
        return new ConversationDetail(toSummary(conversation), messages);
    }

    @Transactional
    public void deleteConversation(String ownerKey, String conversationId) {
        AiConversationEntity conversation = requireOwned(ownerKey, conversationId);
        messageRepository.deleteByConversationId(conversation.getId());
        conversationRepository.delete(conversation);
    }

    /** 打开已有会话或新建会话；conversationId 存在但不属于当前归属时统一 404，不泄露会话是否存在。 */
    @Transactional
    public ConversationSummary findOrCreate(String ownerKey, String conversationId, String firstMessage) {
        if (conversationId != null && !conversationId.isBlank()) {
            return toSummary(requireOwned(ownerKey, conversationId.trim()));
        }
        LocalDateTime now = LocalDateTime.now(clock);
        AiConversationEntity entity = new AiConversationEntity();
        entity.setId(UUID.randomUUID().toString());
        entity.setOwnerKey(ownerKey);
        entity.setTitle(titleFrom(firstMessage));
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        conversationRepository.save(entity);
        return toSummary(entity);
    }

    /** 本次提问之前最近若干条有效消息，用于模型理解上下文；不包含本轮刚写入的用户消息。 */
    @Transactional(readOnly = true)
    public List<AiChatService.ChatTurn> recentTurns(String conversationId) {
        List<AiMessageEntity> all = messageRepository
                .findByConversationIdOrderByCreatedAtAscIdAsc(conversationId);
        List<AiChatService.ChatTurn> turns = new ArrayList<>();
        int from = Math.max(0, all.size() - HISTORY_LIMIT);
        for (AiMessageEntity message : all.subList(from, all.size())) {
            if (!"user".equals(message.getRole()) && !"assistant".equals(message.getRole())) continue;
            if (message.getContent() == null || message.getContent().isBlank()) continue;
            turns.add(new AiChatService.ChatTurn(message.getRole(), message.getContent()));
        }
        return turns;
    }

    @Transactional
    public MessageView appendUserMessage(String conversationId, String content) {
        return toMessageView(append(conversationId, "user", content, null, null));
    }

    @Transactional
    public MessageView appendAssistantMessage(String conversationId, String content, String mode,
                                              ChatResponse response) {
        MessageMeta meta = new MessageMeta(response.query(), response.books(), response.faqs(),
                response.recommendations(), response.previews());
        String metadataJson = null;
        try {
            metadataJson = objectMapper.writeValueAsString(meta);
        } catch (JsonProcessingException e) {
            log.warn("AI 消息来源元数据序列化失败：{}", e.getOriginalMessage());
        }
        return toMessageView(append(conversationId, "assistant", content, mode, metadataJson));
    }

    private AiMessageEntity append(String conversationId, String role, String content,
                                   String mode, String metadataJson) {
        AiConversationEntity conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> BusinessException.notFound("对话不存在或已删除"));
        LocalDateTime now = LocalDateTime.now(clock);
        AiMessageEntity message = new AiMessageEntity();
        message.setId(UUID.randomUUID().toString());
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        message.setMode(mode);
        message.setMetadataJson(metadataJson);
        message.setCreatedAt(now);
        messageRepository.save(message);
        conversation.setUpdatedAt(now);
        conversationRepository.save(conversation);
        return message;
    }

    private AiConversationEntity requireOwned(String ownerKey, String conversationId) {
        return conversationRepository.findByIdAndOwnerKey(conversationId, ownerKey)
                .orElseThrow(() -> BusinessException.notFound("对话不存在或已删除"));
    }

    private ConversationSummary toSummary(AiConversationEntity entity) {
        return new ConversationSummary(entity.getId(), entity.getTitle(),
                entity.getCreatedAt(), entity.getUpdatedAt());
    }

    private MessageView toMessageView(AiMessageEntity entity) {
        MessageMeta meta = null;
        if (entity.getMetadataJson() != null && !entity.getMetadataJson().isBlank()) {
            try {
                meta = objectMapper.readValue(entity.getMetadataJson(), MessageMeta.class);
            } catch (JsonProcessingException e) {
                log.warn("AI 消息来源元数据解析失败：{}", e.getOriginalMessage());
            }
        }
        return new MessageView(entity.getId(), entity.getRole(), entity.getContent(),
                entity.getMode(), entity.getCreatedAt(), meta);
    }

    private static String titleFrom(String firstMessage) {
        if (firstMessage == null) return "新的对话";
        String singleLine = firstMessage.replaceAll("\\s+", " ").trim();
        if (singleLine.isEmpty()) return "新的对话";
        return singleLine.length() <= 32 ? singleLine : singleLine.substring(0, 32) + "…";
    }
}
