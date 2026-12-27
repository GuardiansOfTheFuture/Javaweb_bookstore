package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.BusinessException;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.domain.UserEntity;
import com.bookstore.dto.AuthRequests.LoginRequest;
import com.bookstore.dto.AuthRequests.RegisterRequest;
import com.bookstore.dto.UserDto;
import com.bookstore.repository.UserRepository;
import com.bookstore.security.AuthService;
import com.bookstore.security.LoginThrottleService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;
    private final UserRepository userRepository;
    private final LoginThrottleService loginThrottle;

    public AuthController(AuthService authService, UserRepository userRepository,
                          LoginThrottleService loginThrottle) {
        this.authService = authService;
        this.userRepository = userRepository;
        this.loginThrottle = loginThrottle;
    }

    @PostMapping("/register")
    public ApiResponse<AuthService.AuthResult> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok("注册成功", authService.register(request));
    }

    /**
     * 登录前查锁定状态、成功后清零计数、401 失败累加计数（用户名不存在与口令错误口径一致）。
     * 限流只包住登录接口：注册不受影响，改密接口需登录态、不接入（见 README 限流策略）。
     */
    @PostMapping("/login")
    public ApiResponse<AuthService.AuthResult> login(@Valid @RequestBody LoginRequest request) {
        String username = request.username().trim();
        loginThrottle.checkAllowed(username);
        try {
            AuthService.AuthResult result = authService.login(request);
            loginThrottle.onSuccess(username);
            return ApiResponse.ok("登录成功", result);
        } catch (BusinessException e) {
            if (e.getStatus() == 401) {
                loginThrottle.onFailure(username);
            }
            throw e;
        }
    }

    @RequireAuth
    @GetMapping("/me")
    public ApiResponse<UserDto> me() {
        String userId = AuthContext.require().userId();
        UserEntity entity = userRepository.findById(userId)
                .orElseThrow(() -> BusinessException.unauthorized("请先登录"));
        return ApiResponse.ok(UserDto.from(entity, AuthContext.require().admin()));
    }

    @RequireAuth
    @PostMapping("/logout")
    public ApiResponse<Void> logout(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        if (authorization != null && authorization.startsWith("Bearer ")) {
            authService.logout(authorization.substring(7).trim());
        }
        return ApiResponse.ok("已退出登录", null);
    }
}
