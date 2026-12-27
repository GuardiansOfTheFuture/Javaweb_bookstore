package com.bookstore.security;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.UserEntity;
import com.bookstore.dto.AuthRequests.LoginRequest;
import com.bookstore.dto.AuthRequests.RegisterRequest;
import com.bookstore.dto.UserDto;
import com.bookstore.repository.UserRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bearer-token authentication backed by an in-memory session store.
 * Stateless from the browser's point of view (no cookie / CSRF exposure),
 * easy to replace with Spring Security + JWT in production.
 * Note: tokens are lost on backend restart.
 */
@Service
public class AuthService {
    /** Returned on successful login/register; user never contains a password hash. */
    public record AuthResult(String token, UserDto user) {}

    private final UserRepository userRepository;
    private final Set<String> adminUsernames;
    private final long ttlHours;
    private final Map<String, AuthSession> sessions = new ConcurrentHashMap<>();

    public AuthService(
            UserRepository userRepository,
            @Value("${bookstore.admin-usernames:}") String adminUsernames,
            @Value("${bookstore.auth.token-ttl-hours:12}") long ttlHours) {
        this.userRepository = userRepository;
        this.adminUsernames = Arrays.stream(adminUsernames.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        this.ttlHours = ttlHours;
    }

    @Transactional
    public AuthResult login(LoginRequest request) {
        UserEntity user = userRepository.findByUsername(request.username().trim())
                .orElseThrow(() -> BusinessException.unauthorized("用户名或密码不正确"));
        if (!PasswordHasher.verify(request.password(), user.getPassword())) {
            throw BusinessException.unauthorized("用户名或密码不正确");
        }
        if (PasswordHasher.isLegacy(user.getPassword())) {
            try {
                user.setPassword(PasswordHasher.hash(request.password()));
                userRepository.save(user);
            } catch (RuntimeException e) {
                // Upgrade is best-effort; never fail a valid login because of an old narrow column.
            }
        }
        return issueSession(user);
    }

    @Transactional
    public AuthResult register(RegisterRequest request) {
        String username = request.username().trim();
        if (userRepository.findByUsername(username).isPresent()) {
            throw BusinessException.conflict("用户名已被注册，换一个试试");
        }
        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID().toString());
        user.setUsername(username);
        user.setPassword(PasswordHasher.hash(request.password()));
        user.setPhone(request.phone().trim());
        user.setCellphone(request.cellphone().trim());
        user.setEmail(request.email().trim());
        user.setAddress(request.address().trim());
        userRepository.save(user);
        return issueSession(user);
    }

    public AuthSession authenticate(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        AuthSession session = sessions.get(token);
        if (session == null) {
            return null;
        }
        if (session.isExpired()) {
            sessions.remove(token);
            return null;
        }
        AuthSession refreshed = new AuthSession(session.token(), session.userId(),
                session.username(), session.admin(),
                Instant.now().plus(ttlHours, ChronoUnit.HOURS));
        sessions.put(token, refreshed);
        return refreshed;
    }

    public void logout(String token) {
        if (token != null) {
            sessions.remove(token);
        }
    }

    private AuthResult issueSession(UserEntity user) {
        boolean admin = adminUsernames.contains(user.getUsername());
        String token = UUID.randomUUID().toString();
        sessions.put(token, new AuthSession(token, user.getId(), user.getUsername(),
                admin, Instant.now().plus(ttlHours, ChronoUnit.HOURS)));
        return new AuthResult(token, UserDto.from(user, admin));
    }
}
