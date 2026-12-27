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

    public AuthController(AuthService authService, UserRepository userRepository) {
        this.authService = authService;
        this.userRepository = userRepository;
    }

    @PostMapping("/register")
    public ApiResponse<AuthService.AuthResult> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok("注册成功", authService.register(request));
    }

    @PostMapping("/login")
    public ApiResponse<AuthService.AuthResult> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok("登录成功", authService.login(request));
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
