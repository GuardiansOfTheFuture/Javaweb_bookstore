package com.bookstore.controller;

import com.bookstore.service.AdminService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Serves demo covers from BookStore/WebRoot/images and admin-uploaded covers. */
@RestController
public class ImageController {
    private final AdminService adminService;

    public ImageController(AdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping("/api/images/{filename}")
    public ResponseEntity<byte[]> get(@PathVariable String filename) throws IOException {
        Path file = adminService.resolveImage(filename);
        String ext = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String mime = switch (ext) {
            case "svg" -> "image/svg+xml";
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "webp" -> "image/webp";
            case "gif" -> "image/gif";
            default -> "application/octet-stream";
        };
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(mime))
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)))
                .header("X-Content-Type-Options", "nosniff")
                .body(Files.readAllBytes(file));
    }
}
