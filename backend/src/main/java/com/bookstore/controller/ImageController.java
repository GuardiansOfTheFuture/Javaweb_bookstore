package com.bookstore.controller;

import com.bookstore.service.AdminService;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves admin-uploaded covers from imagesDir, falling back to bundled classpath:/covers/ demo covers.
 *
 * 缓存口径：max-age=1 小时 + 强 ETag（图片字节 SHA-256）。新鲜期内浏览器
 * 直接用本地副本；过期后带 If-None-Match 回源校验，未变返回 304 不传图，
 * 管理员同名覆盖封面后字节变、ETag 变，校验即拿到新图，不会长期看旧封面。
 */
@RestController
public class ImageController {
    private final AdminService adminService;

    public ImageController(AdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping("/api/images/{filename}")
    public ResponseEntity<byte[]> get(
            @PathVariable String filename,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false)
            String ifNoneMatch) throws IOException {
        byte[] body = adminService.readImage(filename);
        String etag = etagOf(body);
        CacheControl cacheControl = CacheControl.maxAge(Duration.ofHours(1));
        if (matches(ifNoneMatch, etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(etag)
                    .cacheControl(cacheControl)
                    .build();
        }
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
                .cacheControl(cacheControl)
                .eTag(etag)
                // X-Content-Type-Options 等安全头由 SecurityHeadersFilter 全站统一设置
                .body(body);
    }

    /** 强 ETag：字节 SHA-256 十六进制、带引号（RFC 9110 强校验器格式）。 */
    static String etagOf(byte[] body) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(body);
            return "\"" + HexFormat.of().formatHex(digest) + "\"";
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 是 JDK 必备算法，走不到这里；真走到宁可抛错不发假 ETag
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    /**
     * If-None-Match 命中判定：支持 *、逗号分隔多值、W/ 弱前缀
     * （弱比较只比不透明标签本身，RFC 9110 条件 GET 用弱比较）。
     */
    static boolean matches(String ifNoneMatch, String etag) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank()) {
            return false;
        }
        for (String candidate : ifNoneMatch.split(",")) {
            String tag = candidate.trim();
            if (tag.equals("*") || tag.equals(etag) || tag.equals("W/" + etag)) {
                return true;
            }
        }
        return false;
    }
}
