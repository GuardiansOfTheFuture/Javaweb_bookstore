package com.bookstore.dto;

import java.util.List;

/**
 * 订单一键复购（再次购买）响应：
 * - cart：合并后的完整购物车（复用 CartDto，含 cartToken/items/totalQuantity/totalPrice/warnings，价格实时读 book 表）；
 * - added：本次实际加入数量 > 0 的合并明细（含全量加入与部分封顶加入，部分封顶在 reason 注明封顶原因）；
 * - skipped：本次实际加入数量 = 0（完全未加入）的合并明细，reason 必为具体人话原因；
 * - addedTotalQuantity：本次实际加入购物车的总件数（added 各条 addedQuantity 之和）；
 * - skippedCount：未全量加入的合并明细条数 = skipped.size()（完全跳过）+ added 中 addedQuantity < requestedQuantity 的部分封顶条数。
 *
 * 口径说明：同一本书在订单里多行先合并 requestedQuantity 再处理；不做幂等去重，重复点击每次按规则再累加直到库存/99 封顶。
 */
public record BuyAgainDto(
        CartDto cart,
        List<BuyAgainItemDto> added,
        List<BuyAgainItemDto> skipped,
        int addedTotalQuantity,
        int skippedCount
) {
    /**
     * 单条合并明细：bookId（已删书行仍返回原 book_id，空关联可空）、bookName（当前书名；无快照且书已删时回退「该图书」）、
     * requestedQuantity 请求数量（合并后）、addedQuantity 实际加入数量、reason 人话说明（全量加入为「已加入」）。
     */
    public record BuyAgainItemDto(
            String bookId,
            String bookName,
            int requestedQuantity,
            int addedQuantity,
            String reason
    ) {}
}
