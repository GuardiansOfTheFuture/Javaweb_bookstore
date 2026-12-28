package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.FaqEntity;
import com.bookstore.dto.AdminRequests.FaqRequest;
import com.bookstore.dto.FaqDto;
import com.bookstore.repository.FaqRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Admin CRUD + enable/disable for the knowledge-base FAQ table. */
@Service
public class FaqService {
    private final FaqRepository faqRepository;
    private final Clock clock;

    public FaqService(FaqRepository faqRepository, Clock clock) {
        this.faqRepository = faqRepository;
        this.clock = clock;
    }

    public List<FaqDto> listAll() {
        return faqRepository.findAllByOrderBySortOrderAscCreatedAtAscIdAsc().stream()
                .map(FaqDto::from).toList();
    }

    @Transactional
    public FaqDto create(FaqRequest request) {
        LocalDateTime now = LocalDateTime.now(clock);
        FaqEntity entity = new FaqEntity();
        entity.setId(UUID.randomUUID().toString());
        apply(entity, request);
        entity.setEnabled(request.enabled() == null || request.enabled());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        return FaqDto.from(faqRepository.save(entity));
    }

    @Transactional
    public FaqDto update(String id, FaqRequest request) {
        FaqEntity entity = require(id);
        apply(entity, request);
        if (request.enabled() != null) {
            entity.setEnabled(request.enabled());
        }
        entity.setUpdatedAt(LocalDateTime.now(clock));
        return FaqDto.from(faqRepository.save(entity));
    }

    @Transactional
    public void delete(String id) {
        faqRepository.delete(require(id));
    }

    /** 删除前读取问题摘要用于审计日志；不存在时返回 null，业务错误仍由 delete 抛出，保持原有报错口径。 */
    @Transactional(readOnly = true)
    public String questionOf(String id) {
        return faqRepository.findById(id).map(FaqEntity::getQuestion).orElse(null);
    }

    @Transactional
    public FaqDto setEnabled(String id, boolean enabled) {
        FaqEntity entity = require(id);
        entity.setEnabled(enabled);
        entity.setUpdatedAt(LocalDateTime.now(clock));
        return FaqDto.from(faqRepository.save(entity));
    }

    private FaqEntity require(String id) {
        return faqRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("常见问题不存在"));
    }

    private void apply(FaqEntity entity, FaqRequest request) {
        entity.setQuestion(request.question().trim());
        entity.setAnswer(request.answer().trim());
        entity.setKeywords(normalizeKeywords(request.keywords()));
        entity.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
    }

    /** Comma-separated keywords (English or Chinese comma), trimmed and de-duplicated. */
    static String normalizeKeywords(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        return Arrays.stream(raw.split("[,，]"))
                .map(String::trim).filter(s -> !s.isEmpty()).distinct()
                .collect(Collectors.joining(","));
    }
}
