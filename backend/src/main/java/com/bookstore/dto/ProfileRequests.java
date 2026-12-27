package com.bookstore.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Self-service account requests. There is deliberately no userId / username / admin field:
 * the acting user always comes from AuthContext (the authenticated session), and unknown
 * JSON properties are ignored so a forged userId in the body can never target another row.
 */
public final class ProfileRequests {
    private ProfileRequests() {}

    /** Only columns that already exist on the `user` table; username is intentionally absent. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProfileUpdateRequest(
            @NotBlank(message = "请输入联系电话")
            @Size(max = 40, message = "联系电话不能超过 40 个字")
            String phone,
            @NotBlank(message = "请输入手机号")
            @Size(max = 40, message = "手机号不能超过 40 个字")
            String cellphone,
            @NotBlank(message = "请输入邮箱")
            @Email(message = "邮箱格式不正确，请检查后重试")
            @Size(max = 40, message = "邮箱不能超过 40 个字")
            String email,
            @NotBlank(message = "请输入收货地址")
            @Size(max = 255, message = "收货地址不能超过 255 个字")
            String address
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChangePasswordRequest(
            @NotBlank(message = "请输入当前密码")
            @Size(max = 100, message = "当前密码过长")
            String currentPassword,
            @NotBlank(message = "请输入新密码")
            @Size(min = 6, max = 100, message = "新密码长度需为 6-100 个字符")
            String newPassword
    ) {}
}
