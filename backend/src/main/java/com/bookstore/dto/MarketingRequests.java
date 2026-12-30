package com.bookstore.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public final class MarketingRequests {
    private MarketingRequests() {}

    /** 后台创建秒杀活动：库存从图书可售库存中一次性预扣，价格必须低于原价。 */
    public record SeckillCreateRequest(
            @NotBlank(message = "请选择秒杀图书")
            @Size(max = 40, message = "图书 id 过长")
            String bookId,
            @NotBlank(message = "请填写活动标题")
            @Size(min = 2, max = 80, message = "活动标题需为 2-80 个字符")
            String title,
            @Size(max = 300, message = "活动说明最多 300 字")
            String description,
            @NotNull(message = "请填写秒杀价")
            @DecimalMin(value = "0.01", message = "秒杀价至少 0.01 元")
            Double seckillPrice,
            @NotNull(message = "请填写秒杀库存")
            @Min(value = 1, message = "秒杀库存至少 1 本")
            @Max(value = 9999, message = "秒杀库存最多 9999 本")
            Integer totalStock,
            @NotNull(message = "请填写每人限购数量")
            @Min(value = 1, message = "每人限购至少 1 本")
            @Max(value = 99, message = "每人限购最多 99 本")
            Integer perUserLimit,
            @NotNull(message = "请选择开始时间")
            LocalDateTime startsAt,
            @NotNull(message = "请选择结束时间")
            LocalDateTime endsAt
    ) {}

    /** 秒杀抢购：requestId 由客户端生成（建议 UUID），同 requestId 重试幂等。 */
    public record SeckillPurchaseRequest(
            @NotBlank(message = "缺少请求编号，请刷新页面后重试")
            @Pattern(regexp = "[A-Za-z0-9_-]{8,64}", message = "请求编号格式不正确")
            String requestId,
            @Min(value = 1, message = "至少抢购 1 本")
            @Max(value = 99, message = "单次最多抢购 99 本")
            Integer quantity
    ) {}

    /** 后台创建优惠券模板；type=FIXED 时 value 为减免金额，PERCENT 时 value 为折后比例（0.85=8.5 折）。 */
    public record CouponCreateRequest(
            @NotBlank(message = "请填写优惠券名称")
            @Size(min = 2, max = 80, message = "券名称需为 2-80 个字符")
            String name,
            @Size(max = 200, message = "券说明最多 200 字")
            String description,
            @NotBlank(message = "请选择券类型")
            @Pattern(regexp = "FIXED|PERCENT", message = "券类型只能是满减或折扣")
            String type,
            @NotNull(message = "请填写使用门槛")
            @DecimalMin(value = "0", message = "使用门槛不能为负数")
            Double thresholdAmount,
            @NotNull(message = "请填写优惠面值")
            @DecimalMin(value = "0.01", message = "优惠面值必须大于 0")
            Double value,
            @NotNull(message = "请填写发放总量")
            @Min(value = 1, message = "发放总量至少 1 张")
            @Max(value = 1000000, message = "发放总量过大")
            Integer totalCount,
            @NotNull(message = "请填写每人限领数量")
            @Min(value = 1, message = "每人限领至少 1 张")
            @Max(value = 100, message = "每人限领最多 100 张")
            Integer perUserLimit,
            @NotNull(message = "请选择生效时间")
            LocalDateTime validFrom,
            @NotNull(message = "请选择失效时间")
            LocalDateTime validUntil
    ) {}
}
