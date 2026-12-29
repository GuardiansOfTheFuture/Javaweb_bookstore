package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.PageResponse;
import com.bookstore.domain.FaqEntity;
import com.bookstore.dto.AdminRequests.FaqRequest;
import com.bookstore.dto.FaqDto;
import com.bookstore.repository.FaqRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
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

    private static final int MAX_SIZE = 100;

    /**
     * 后台 FAQ 分页列表（含停用行）：排序与旧全量列表一致（sortOrder/createdAt/id 升序）；
     * q 对问题/回答/关键词不区分大小写模糊匹配（trim+小写+escapeLike，空=不筛选，>100 字 400）；
     * enabled 可选 true/false（大小写不敏感，空白=全部，非法值 400 人话不静默忽略）；
     * 筛选/分页全在数据库层，totalElements 为筛选后条数。page>=1、size 1~100，
     * 越界/非数字 400 人话（与通知/地址簿分页同一口径）。只读，不写审计；
     * 知识库检索仍只读 enabled=true 行，不受本列表筛选影响。
     */
    @Transactional(readOnly = true)
    public PageResponse<FaqDto> list(String pageRaw, String sizeRaw, String q, String enabledRaw) {
        int page = parsePage(pageRaw);
        int size = parseSize(sizeRaw);
        String keyword = q == null ? "" : q.trim();
        if (keyword.length() > 100) {
            throw BusinessException.badRequest("搜索关键词过长，请缩短后重试");
        }
        Boolean enabled = parseEnabled(enabledRaw);
        String pattern = keyword.isEmpty() ? null
                : "%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%";
        Page<FaqEntity> result = faqRepository.findPage(
                pattern != null, pattern, enabled != null, Boolean.TRUE.equals(enabled),
                PageRequest.of(page - 1, size));
        return PageResponse.of(result.getContent().stream().map(FaqDto::from).toList(),
                page, size, result.getTotalElements());
    }

    private static Boolean parseEnabled(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if ("true".equals(value)) {
            return Boolean.TRUE;
        }
        if ("false".equals(value)) {
            return Boolean.FALSE;
        }
        throw BusinessException.badRequest("启用状态筛选只能是 true（启用中）或 false（已停用），请重新选择");
    }

    /** LIKE 通配符字面转义（转义符 '!'），与地址簿/通知 escapeLike 同一口径。 */
    private static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static int parsePage(String raw) {
        try {
            int value = Integer.parseInt(raw == null ? "" : raw.trim());
            if (value < 1) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw BusinessException.badRequest("页码必须是大于等于 1 的整数，请检查后重试");
        }
    }

    private static int parseSize(String raw) {
        try {
            int value = Integer.parseInt(raw == null ? "" : raw.trim());
            if (value < 1 || value > MAX_SIZE) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw BusinessException.badRequest("每页条数必须是 1 到 100 之间的整数，请检查后重试");
        }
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
