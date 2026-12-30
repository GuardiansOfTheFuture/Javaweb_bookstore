package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.common.BusinessException;
import com.bookstore.service.AdminService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

/**
 * 封面上传文件头（magic bytes）校验：扩展名可改名伪造，
 * 内容与扩展名不符必须 400 人话拒绝且绝不落盘。
 */
class AdminCoverUploadMagicBytesTest {

    @TempDir
    Path imagesDir;

    private AdminService service() {
        return new AdminService(null, null, null, imagesDir.toString(), 5);
    }

    private static MockMultipartFile file(String filename, byte[] bytes) {
        return new MockMultipartFile("file", filename, "application/octet-stream", bytes);
    }

    private long fileCount() throws IOException {
        try (var stream = Files.list(imagesDir)) {
            return stream.count();
        }
    }

    @Test
    void realPngUploadsAndContentMatches() throws IOException {
        byte[] png = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x01};
        String filename = service().uploadCover(file("cover.png", png));
        assertTrue(filename.endsWith(".png"));
        assertArrayEquals(png, Files.readAllBytes(imagesDir.resolve(filename)));
    }

    @Test
    void htmlRenamedToJpgIsRejectedAndNothingWritten() throws IOException {
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service().uploadCover(file("evil.jpg", html)));
        assertEquals(400, e.getStatus());
        assertTrue(e.getMessage().contains("内容与扩展名不符"));
        assertEquals(0, fileCount());
    }

    @Test
    void pngContentRenamedToGifIsRejected() throws IOException {
        byte[] png = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        assertThrows(BusinessException.class, () -> service().uploadCover(file("cover.gif", png)));
        assertEquals(0, fileCount());
    }

    @Test
    void webpHeaderAcceptedButRiffWaveRejected() throws IOException {
        byte[] webp = "RIFF\u0010\u0000\u0000\u0000WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1);
        String filename = service().uploadCover(file("cover.webp", webp));
        assertTrue(filename.endsWith(".webp"));

        byte[] wave = "RIFF\u0010\u0000\u0000\u0000WAVEfmt ".getBytes(StandardCharsets.ISO_8859_1);
        assertThrows(BusinessException.class, () -> service().uploadCover(file("sound.webp", wave)));
        assertEquals(1, fileCount());
    }

    @Test
    void tooShortFileIsRejected() throws IOException {
        assertThrows(BusinessException.class,
                () -> service().uploadCover(file("tiny.png", new byte[] {(byte) 0x89, 0x50})));
        assertEquals(0, fileCount());
    }

    @Test
    void jpegAndGifHeadersAccepted() throws IOException {
        String jpg = service().uploadCover(file("a.jpeg",
                new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00}));
        assertTrue(jpg.endsWith(".jpeg"));
        String gif = service().uploadCover(file("b.gif",
                "GIF89a".getBytes(StandardCharsets.US_ASCII)));
        assertTrue(gif.endsWith(".gif"));
        assertEquals(2, fileCount());
    }
}
