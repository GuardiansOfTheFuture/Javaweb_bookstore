package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.dto.KbSearchResponse;
import com.bookstore.security.KnowledgeSearchRateLimitService;
import com.bookstore.service.KnowledgeSearchService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/kb")
public class KnowledgeController {
    private final KnowledgeSearchService searchService;
    private final KnowledgeSearchRateLimitService rateLimitService;

    public KnowledgeController(KnowledgeSearchService searchService,
                               KnowledgeSearchRateLimitService rateLimitService) {
        this.searchService = searchService;
        this.rateLimitService = rateLimitService;
    }

    /**
     * Equivalent to legacy GET /client/KnowledgeSearchServlet?q=&limit=.
     * 公开搜索不加鉴权（既有产品口径），但进入检索前先过独立限流：
     * 检索会触发 Embedding 外呼，不限流等于绕过 /api/ai/chat 的额度防护。
     * 限流只加在控制器层，AI 对话内部调用检索不被双重计数。
     */
    @GetMapping("/search")
    public ApiResponse<KbSearchResponse> search(
            @RequestParam String q,
            @RequestParam(defaultValue = "5") int limit,
            HttpServletRequest request) {
        rateLimitService.checkAllowed(rateLimitService.resolveClientIp(request));
        return ApiResponse.ok(searchService.search(q, limit));
    }
}
