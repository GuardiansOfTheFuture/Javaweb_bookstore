package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.dto.KbSearchResponse;
import com.bookstore.service.KnowledgeSearchService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/kb")
public class KnowledgeController {
    private final KnowledgeSearchService searchService;

    public KnowledgeController(KnowledgeSearchService searchService) {
        this.searchService = searchService;
    }

    /** Equivalent to legacy GET /client/KnowledgeSearchServlet?q=&limit=. */
    @GetMapping("/search")
    public ApiResponse<KbSearchResponse> search(
            @RequestParam String q,
            @RequestParam(defaultValue = "5") int limit) {
        return ApiResponse.ok(searchService.search(q, limit));
    }
}
