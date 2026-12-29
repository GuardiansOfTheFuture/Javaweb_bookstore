package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.dto.AiRequests.ChatRequest;
import com.bookstore.dto.AiRequests.ChatResponse;
import com.bookstore.security.AiChatRateLimitService;
import com.bookstore.service.AiChatService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai")
public class AiController {
    private final AiChatService aiChatService;
    private final AiChatRateLimitService rateLimit;

    public AiController(AiChatService aiChatService, AiChatRateLimitService rateLimit) {
        this.aiChatService = aiChatService;
        this.rateLimit = rateLimit;
    }

    @PostMapping("/chat")
    public ApiResponse<ChatResponse> chat(@Valid @RequestBody ChatRequest request,
                                          HttpServletRequest httpRequest) {
        // 公开接口先限流再干活：超限直接 429，不查知识库、不调用大模型烧额度。
        rateLimit.checkAllowed(rateLimit.resolveClientIp(httpRequest));
        return ApiResponse.ok(aiChatService.chat(request.message()));
    }
}
