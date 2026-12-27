package com.bookstore.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Production single-port deployment: serve Vite's built index.html for SPA routes.
 * Put frontend/dist here (or point spring.web.resources.static-locations at it).
 * API paths always start with /api and are never forwarded.
 */
@Controller
@ConditionalOnProperty(name = "bookstore.spa-enabled", havingValue = "true", matchIfMissing = true)
public class SpaController {

    @GetMapping({"/", "/{path:[^\\.]*}"})
    public String forward(HttpServletRequest request) {
        String accept = request.getHeader("Accept");
        if (accept != null && accept.contains("text/html")) {
            return "forward:/index.html";
        }
        return "forward:/index.html";
    }
}
