package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.dto.AdminRequests.BookRequest;
import com.bookstore.dto.BookDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AdminService {
    private static final Set<String> ALLOWED_UPLOAD_EXT =
            Set.of("png", "jpg", "jpeg", "webp", "gif");
    private static final long MAX_COVER_BYTES = 5L * 1024 * 1024;

    private final BookRepository bookRepository;
    private final CategoryRepository categoryRepository;
    private final CatalogService catalogService;
    private final Path imagesDir;

    public AdminService(BookRepository bookRepository, CategoryRepository categoryRepository,
                        CatalogService catalogService,
                        @Value("${bookstore.images-dir:../BookStore/WebRoot/images}") String imagesDir) {
        this.bookRepository = bookRepository;
        this.categoryRepository = categoryRepository;
        this.catalogService = catalogService;
        this.imagesDir = Paths.get(imagesDir).toAbsolutePath().normalize();
    }

    @Transactional
    public BookDto createBook(BookRequest request) {
        CategoryEntity category = requireCategory(request.categoryId());
        ensureUniqueName(request.name().trim(), null);
        BookEntity book = new BookEntity();
        book.setId(UUID.randomUUID().toString());
        apply(book, request, category);
        // 与书目列表/详情共用同一汇总口径（真实评价汇总，不编造）。
        return catalogService.toDto(bookRepository.save(book));
    }

    @Transactional
    public BookDto updateBook(String id, BookRequest request) {
        BookEntity book = bookRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("图书不存在"));
        CategoryEntity category = requireCategory(request.categoryId());
        ensureUniqueName(request.name().trim(), id);
        apply(book, request, category);
        // 与书目列表/详情共用同一汇总口径（真实评价汇总，不编造）。
        return catalogService.toDto(bookRepository.save(book));
    }

    @Transactional
    public void deleteBook(String id) {
        if (!bookRepository.existsById(id)) {
            throw BusinessException.notFound("图书不存在");
        }
        bookRepository.deleteById(id);
    }

    public String uploadCover(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw BusinessException.badRequest("请选择要上传的封面图片");
        }
        if (file.getSize() > MAX_COVER_BYTES) {
            throw BusinessException.badRequest("封面图片不能超过 5MB");
        }
        String original = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        int dot = original.lastIndexOf('.');
        String ext = dot < 0 ? "" : original.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!ALLOWED_UPLOAD_EXT.contains(ext)) {
            throw BusinessException.badRequest("仅支持 png/jpg/jpeg/webp/gif 格式的封面图片");
        }
        String filename = UUID.randomUUID() + "." + ext;
        try {
            Files.createDirectories(imagesDir);
            Files.copy(file.getInputStream(), imagesDir.resolve(filename),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw BusinessException.badRequest("封面上传失败，请稍后重试");
        }
        return filename;
    }

    /** Strict allow-list prevents path traversal when serving /api/images/{filename}. */
    public Path resolveImage(String filename) {
        if (filename == null || !filename.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,120}")) {
            throw BusinessException.notFound("图片不存在");
        }
        Path target = imagesDir.resolve(filename).normalize();
        if (!target.startsWith(imagesDir) || !Files.isRegularFile(target)) {
            throw BusinessException.notFound("图片不存在");
        }
        return target;
    }

    private void apply(BookEntity book, BookRequest request, CategoryEntity category) {
        book.setName(request.name().trim());
        book.setAuthor(request.author().trim());
        book.setPrice(request.price());
        book.setImage(request.image() == null ? null : request.image().trim());
        book.setDescription(request.description() == null ? null : request.description().trim());
        Integer stock = request.stock();
        if (stock != null && stock < 0) {
            throw BusinessException.badRequest("库存不能为负数，留空表示库存未知");
        }
        book.setStock(stock);
        book.setCategory(category);
    }

    private CategoryEntity requireCategory(String id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> BusinessException.badRequest("所选分类不存在"));
    }

    private void ensureUniqueName(String name, String excludeId) {
        bookRepository.findByName(name).ifPresent(existing -> {
            if (!existing.getId().equals(excludeId)) {
                throw BusinessException.conflict("同名图书已存在");
            }
        });
    }
}
