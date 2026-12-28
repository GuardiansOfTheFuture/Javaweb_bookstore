package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.UserAddressEntity;
import com.bookstore.domain.UserEntity;
import com.bookstore.dto.AddressDto;
import com.bookstore.dto.AddressRequests.AddressRequest;
import com.bookstore.dto.ShippingSnapshot;
import com.bookstore.repository.UserAddressRepository;
import com.bookstore.repository.UserRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 收货地址簿（第 13 张表 user_address）。目标用户由控制器从 AuthContext（登录会话）传入，
 * 服务不接受任何可选择其他用户的参数；所有写操作都在类级 @Transactional 的同一事务内完成，
 * 因此「清其他默认 + 设新默认」「删默认 + 最早一条升默认」要么一起提交要么一起回滚。
 *
 * 不变式：本人地址 ≤ 10 条；有地址就有且只有一个默认地址；列表默认排第一、其余按创建时间倒序
 * （同一时刻用 id 倒序兜底）；下单快照是纯文本拷贝，与地址簿行彻底解耦。
 */
@Service
@Transactional
public class AddressService {
    public static final int MAX_ADDRESSES = 10;
    private static final Pattern PHONE = Pattern.compile("[0-9+\\- ]{5,20}");

    private final UserAddressRepository addressRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    public AddressService(UserAddressRepository addressRepository, UserRepository userRepository, Clock clock) {
        this.addressRepository = addressRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    /** 本人地址列表：默认地址排第一，其余按 created_at 倒序（同一时刻用 id 倒序兜底，稳定可复现）。 */
    @Transactional(readOnly = true)
    public List<AddressDto> list(String userId) {
        List<UserAddressEntity> rows = new ArrayList<>(addressRepository.findByUserId(userId));
        rows.sort((a, b) -> {
            int byDefault = Boolean.compare(!isDefault(a), !isDefault(b));
            if (byDefault != 0) return byDefault;
            int byCreated = compareDesc(a.getCreatedAt(), b.getCreatedAt());
            if (byCreated != 0) return byCreated;
            return compareDesc(a.getId(), b.getId());
        });
        return rows.stream().map(AddressDto::from).toList();
    }

    /**
     * 新增地址：校验人话报错、超过 10 条上限先删旧地址、第一个地址自动设为默认；
     * isDefault=true 时同事务内把本人其他默认清掉（至多一个默认）。
     */
    public AddressDto add(String userId, AddressRequest request) {
        Cleaned c = clean(request);
        if (addressRepository.countByUserId(userId) >= MAX_ADDRESSES) {
            throw BusinessException.badRequest("最多只能保存 10 条收货地址，请先删除旧地址再新增");
        }
        List<UserAddressEntity> rows = addressRepository.findByUserId(userId);
        LocalDateTime now = now();
        boolean makeDefault = rows.isEmpty() || Boolean.TRUE.equals(request == null ? null : request.isDefault());
        if (makeDefault) clearDefaults(rows, now);

        UserAddressEntity row = new UserAddressEntity();
        row.setId(UUID.randomUUID().toString());
        row.setUserId(userId);
        apply(row, c);
        row.setIsDefault(makeDefault);
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        addressRepository.save(row);
        return AddressDto.from(row);
    }

    /**
     * 修改本人地址：只用 (id, user_id) 定位，他人/不存在统一 404 人话提示；
     * isDefault=true 时同事务清其他默认。原本是默认的地址即使不传 isDefault 也保持默认，
     * 保证「有地址就有默认」不被一次编辑破坏。
     */
    public AddressDto update(String userId, String id, AddressRequest request) {
        UserAddressEntity row = requireOwn(userId, id);
        Cleaned c = clean(request);
        LocalDateTime now = now();
        boolean makeDefault = Boolean.TRUE.equals(request == null ? null : request.isDefault());
        if (makeDefault) clearDefaults(addressRepository.findByUserId(userId), now);
        apply(row, c);
        row.setIsDefault(makeDefault || isDefault(row));
        row.setUpdatedAt(now);
        addressRepository.save(row);
        return AddressDto.from(row);
    }

    /** 删除本人地址；删掉默认地址后若还有剩余，创建时间最早的一条自动升为默认。 */
    public void delete(String userId, String id) {
        UserAddressEntity row = requireOwn(userId, id);
        boolean wasDefault = isDefault(row);
        addressRepository.delete(row);
        if (!wasDefault) return;
        List<UserAddressEntity> remaining = addressRepository.findByUserId(userId).stream()
                .filter(r -> !id.equals(r.getId()))
                .toList();
        if (remaining.isEmpty()) return;
        UserAddressEntity earliest = earliest(remaining);
        earliest.setIsDefault(true);
        earliest.setUpdatedAt(now());
        addressRepository.save(earliest);
    }

    /** 设为默认：同事务把本人其他默认清掉，再把目标行置为默认。 */
    public AddressDto setDefault(String userId, String id) {
        UserAddressEntity row = requireOwn(userId, id);
        LocalDateTime now = now();
        clearDefaults(addressRepository.findByUserId(userId), now);
        row.setIsDefault(true);
        row.setUpdatedAt(now);
        addressRepository.save(row);
        return AddressDto.from(row);
    }

    /**
     * 下单收货快照解析（只读，且发生在订单创建之前，非法 addressId 时整单不创建）：
     * 传 addressId → 必须是本人地址（他人/不存在 400 人话）；不传 → 本人默认地址；
     * 没有地址簿地址（或没有默认）→ 回退注册 user.address 字符串（收货人=用户名、电话可空）。
     */
    @Transactional(readOnly = true)
    public ShippingSnapshot snapshotForOrder(String userId, String addressId) {
        if (addressId != null && !addressId.isBlank()) {
            UserAddressEntity row = addressRepository.findByIdAndUserId(addressId, userId)
                    .orElseThrow(() -> BusinessException.badRequest(
                            "选择的收货地址不存在或不属于你，请重新选择收货地址"));
            return ShippingSnapshot.of(row);
        }
        UserAddressEntity def = addressRepository.findByUserId(userId).stream()
                .filter(AddressService::isDefault)
                .findFirst().orElse(null);
        if (def != null) return ShippingSnapshot.of(def);
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> BusinessException.unauthorized("请先登录后下单"));
        return ShippingSnapshot.fallback(user);
    }

    private UserAddressEntity requireOwn(String userId, String id) {
        return addressRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> BusinessException.notFound("收货地址不存在或不属于你，请检查后重试"));
    }

    /** 同事务内清掉所有默认行；只有真正被改的行才落 updated_at。 */
    private void clearDefaults(List<UserAddressEntity> rows, LocalDateTime now) {
        List<UserAddressEntity> changed = new ArrayList<>();
        for (UserAddressEntity r : rows) {
            if (isDefault(r)) {
                r.setIsDefault(false);
                r.setUpdatedAt(now);
                changed.add(r);
            }
        }
        if (!changed.isEmpty()) addressRepository.saveAll(changed);
    }

    /** 创建时间最早的一条；同一时刻用 id 升序兜底，保证「删默认后升默认」稳定可复现。 */
    private UserAddressEntity earliest(List<UserAddressEntity> rows) {
        return rows.stream().min((a, b) -> {
            int byCreated = compareAsc(a.getCreatedAt(), b.getCreatedAt());
            if (byCreated != 0) return byCreated;
            return compareAsc(a.getId(), b.getId());
        }).orElseThrow();
    }

    private static void apply(UserAddressEntity row, Cleaned c) {
        row.setReceiver(c.receiver());
        row.setPhone(c.phone());
        row.setProvince(c.province());
        row.setCity(c.city());
        row.setDistrict(c.district());
        row.setDetail(c.detail());
        row.setLabel(c.label());
    }

    /** 请求体统一去首尾空白后按人话校验；落库的也是去空白后的文本。 */
    private Cleaned clean(AddressRequest request) {
        if (request == null) {
            throw BusinessException.badRequest("请填写完整的收货地址信息");
        }
        String receiver = trimmed(request.receiver(), "请填写收货人");
        requireLength(receiver, 50, "收货人不能超过 50 个字");
        String phone = trimmed(request.phone(), "请填写联系电话");
        if (!PHONE.matcher(phone).matches()) {
            throw BusinessException.badRequest("联系电话只能是 5-20 位数字、+、- 或空格，请重新输入");
        }
        String province = trimmed(request.province(), "请填写省份");
        requireLength(province, 50, "省份不能超过 50 个字");
        String city = trimmed(request.city(), "请填写城市");
        requireLength(city, 50, "城市不能超过 50 个字");
        String district = trimmed(request.district(), "请填写区/县");
        requireLength(district, 50, "区/县不能超过 50 个字");
        String detail = trimmed(request.detail(), "请填写详细地址");
        requireLength(detail, 200, "详细地址不能超过 200 个字");
        String label = request.label() == null ? null : request.label().trim();
        if (label != null && label.isEmpty()) label = null;
        requireLength(label, 20, "标签不能超过 20 个字");
        return new Cleaned(receiver, phone, province, city, district, detail, label);
    }

    private static String trimmed(String raw, String blankMessage) {
        if (raw == null || raw.trim().isEmpty()) {
            throw BusinessException.badRequest(blankMessage);
        }
        return raw.trim();
    }

    private static void requireLength(String value, int max, String message) {
        if (value != null && value.length() > max) {
            throw BusinessException.badRequest(message);
        }
    }

    private static boolean isDefault(UserAddressEntity row) {
        return Boolean.TRUE.equals(row.getIsDefault());
    }

    private static <T extends Comparable<? super T>> int compareDesc(T a, T b) {
        if (a == null) return b == null ? 0 : 1;
        if (b == null) return -1;
        return b.compareTo(a);
    }

    private static <T extends Comparable<? super T>> int compareAsc(T a, T b) {
        if (a == null) return b == null ? 0 : 1;
        if (b == null) return -1;
        return a.compareTo(b);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private record Cleaned(String receiver, String phone, String province, String city,
                           String district, String detail, String label) {}
}
