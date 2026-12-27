package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.BusinessException;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.domain.UserEntity;
import com.bookstore.dto.ProfileRequests.ChangePasswordRequest;
import com.bookstore.dto.ProfileRequests.ProfileUpdateRequest;
import com.bookstore.dto.UserDto;
import com.bookstore.repository.UserRepository;
import com.bookstore.security.AuthService;
import com.bookstore.security.AuthSession;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Logged-in self-service account endpoints. Every handler reads the acting user from
 * AuthContext (populated by AuthInterceptor from the Bearer session); no path variable,
 * query parameter or request field can select another user.
 */
@RestController
@RequestMapping("/api/profile")
@RequireAuth
public class ProfileController {
    private final AuthService authService;
    private final UserRepository userRepository;

    public ProfileController(AuthService authService, UserRepository userRepository) {
        this.authService = authService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public ApiResponse<UserDto> profile() {
        AuthSession session = AuthContext.require();
        UserEntity entity = userRepository.findById(session.userId())
                .orElseThrow(() -> BusinessException.unauthorized("请先登录后再操作"));
        return ApiResponse.ok(UserDto.from(entity, session.admin()));
    }

    @PutMapping
    public ApiResponse<UserDto> updateProfile(@Valid @RequestBody ProfileUpdateRequest request) {
        AuthSession session = AuthContext.require();
        return ApiResponse.ok("资料已保存",
                authService.updateProfile(session.userId(), session.admin(), request));
    }

    @PostMapping("/password")
    public ApiResponse<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        AuthSession session = AuthContext.require();
        authService.changePassword(session.userId(), AuthService.hashToken(session.token()), request);
        return ApiResponse.ok("密码修改成功，其他设备的登录已失效，当前设备保持登录", null);
    }
}
