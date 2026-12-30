package com.bookstore.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthRequests {
    private AuthRequests() {}

    public record LoginRequest(
            @NotBlank(message = "请输入用户名")
            @Size(max = 40, message = "用户名过长")
            String username,
            @NotBlank(message = "请输入密码")
            @Size(max = 100, message = "密码过长")
            String password
    ) {}

    public record RegisterRequest(
            @NotBlank(message = "请输入用户名")
            @Size(min = 2, max = 40, message = "用户名长度需为 2-40 个字符")
            String username,
            @NotBlank(message = "请输入密码")
            @Size(min = 6, max = 100, message = "密码长度需为 6-100 个字符")
            String password,
            @NotBlank(message = "请输入联系电话")
            @Size(max = 40)
            String phone,
            @NotBlank(message = "请输入手机号")
            @Size(max = 40)
            String cellphone,
            @NotBlank(message = "请输入邮箱")
            @Email(message = "邮箱格式不正确")
            @Size(max = 40)
            String email,
            @NotBlank(message = "请输入收货地址")
            @Size(max = 255)
            String address
    ) {}

    /** 刷新访问令牌：只接收刷新令牌本体，不接收 userId 等身份字段。 */
    public record RefreshRequest(
            @NotBlank(message = "缺少刷新令牌，请重新登录")
            @Size(max = 512, message = "刷新令牌格式不正确")
            String refreshToken
    ) {}
}
