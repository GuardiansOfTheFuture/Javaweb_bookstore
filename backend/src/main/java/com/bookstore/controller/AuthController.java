package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.BusinessException;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.domain.UserEntity;
import com.bookstore.dto.AuthRequests.LoginRequest;
import com.bookstore.dto.AuthRequests.RefreshRequest;
import com.bookstore.dto.AuthRequests.RegisterRequest;
import com.bookstore.dto.UserDto;
import com.bookstore.repository.UserRepository;
import com.bookstore.security.AuthService;
import com.bookstore.security.ClientIpResolver;
import com.bookstore.security.LoginIpFailureRateLimitService;
import com.bookstore.security.LoginThrottleService;
import com.bookstore.security.RegisterRateLimitService;
import jakarta.servlet.http.HttpServletRequest;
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
    private final LoginIpFailureRateLimitService loginIpFailureLimit;
    private final RegisterRateLimitService registerRateLimit;
    private final ClientIpResolver clientIpResolver;

    public AuthController(AuthService authService, UserRepository userRepository,
                          LoginThrottleService loginThrottle,
                          LoginIpFailureRateLimitService loginIpFailureLimit,
                          RegisterRateLimitService registerRateLimit,
                          ClientIpResolver clientIpResolver) {
        this.authService = authService;
        this.userRepository = userRepository;
        this.loginThrottle = loginThrottle;
        this.loginIpFailureLimit = loginIpFailureLimit;
        this.registerRateLimit = registerRateLimit;
        this.clientIpResolver = clientIpResolver;
    }

    /**
     * 注册前先按 IP 限流（默认 10 次/10 分钟，全部进入业务层的尝试都计数，
     * 防批量刷号与重名试探用户名）；超限 429 人话提示且不创建用户。
     * 前端注册页透传后端 message 原样显示（client.ts ApiError → RegisterView）。
     */
    @PostMapping("/register")
    public ApiResponse<AuthService.AuthResult> register(@Valid @RequestBody RegisterRequest request,
                                                        HttpServletRequest httpRequest) {
        registerRateLimit.checkAllowed(clientIpResolver.resolve(httpRequest));
        return ApiResponse.ok("注册成功", authService.register(request));
    }

    /**
     * 登录防撞库三层：先查 IP 失败限流（默认 30 次失败/10 分钟，挡换用户名
     * 喷洒；超限 429 且不给用户名计数，防借 IP 限流锁别人账号），再查用户名
     * 锁定状态（锁定拒绝不记 IP 失败），校验 401 失败时两边同时计数，成功
     * 只清用户名计数、不清 IP 失败计数（防拿有效账号重置计数继续喷洒）。
     * 用户名不存在与口令错误口径一致（文案与耗时都对齐，见 AuthService）。
     * 登录限流只包住登录接口；注册另有按 IP 限流（见 register），改密接口需登录态、不接入（见 README 限流策略）。
     */
    @PostMapping("/login")
    public ApiResponse<AuthService.AuthResult> login(@Valid @RequestBody LoginRequest request,
                                                     HttpServletRequest httpRequest) {
        String username = request.username().trim();
        String clientIp = clientIpResolver.resolve(httpRequest);
        loginIpFailureLimit.checkAllowed(clientIp);
        loginThrottle.checkAllowed(username);
        try {
            AuthService.AuthResult result = authService.login(request);
            loginThrottle.onSuccess(username);
            return ApiResponse.ok("登录成功", result);
        } catch (BusinessException e) {
            if (e.getStatus() == 401) {
                loginThrottle.onFailure(username);
                loginIpFailureLimit.recordFailure(clientIp);
            }
            throw e;
        }
    }

    /** 用一次性刷新令牌轮换新 JWT + 新刷新令牌；访问令牌过期后前端静默续期，无需重新输入密码。 */
    @PostMapping("/refresh")
    public ApiResponse<AuthService.AuthResult> refresh(@Valid @RequestBody RefreshRequest request) {
        return ApiResponse.ok("登录已续期", authService.refresh(request.refreshToken()));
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
