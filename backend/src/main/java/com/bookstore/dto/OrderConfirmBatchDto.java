package com.bookstore.dto;

import java.util.List;

/**
 * 后台订单批量确认发货响应：逐单独立处理、部分失败不回滚其他已成功单。
 * total 为去重与计入空白失败项后的报告总条数，恒等于 shippedCount + alreadyShippedCount + failedCount = results.size()。
 * shippedCount 只统计本次真正 PENDING→SHIPPED 流转的单数（不含已 SHIPPED 幂等单）。
 * outcome 取值：SHIPPED（本次发货成功）/ ALREADY_SHIPPED（此前或并发已发货，幂等跳过）/ FAILED（失败，见 message）。
 */
public record OrderConfirmBatchDto(
        int total,
        int shippedCount,
        int alreadyShippedCount,
        int failedCount,
        List<Item> results
) {
    public record Item(
            String orderId,
            String outcome,
            String message
    ) {}
}
