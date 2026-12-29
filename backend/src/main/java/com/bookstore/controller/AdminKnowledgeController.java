package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.config.RequireAdmin;
import com.bookstore.dto.KnowledgeOverviewDto;
import com.bookstore.service.KnowledgeOverviewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 后台知识库概览统计：类级与方法级 @RequireAdmin 双标注。检索测试复用公开 GET /api/kb/search。 */
@RestController
@RequestMapping("/api/admin/knowledge")
@RequireAdmin
public class AdminKnowledgeController {
    private final KnowledgeOverviewService overviewService;

    public AdminKnowledgeController(KnowledgeOverviewService overviewService) {
        this.overviewService = overviewService;
    }

    @GetMapping("/overview")
    @RequireAdmin
    public ApiResponse<KnowledgeOverviewDto> overview() {
        return ApiResponse.ok(overviewService.getOverview());
    }
}
