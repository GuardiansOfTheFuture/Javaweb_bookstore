package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bookstore.common.BusinessException;
import com.bookstore.dto.AuthRequests.LoginRequest;
import com.bookstore.dto.AuthRequests.RegisterRequest;
import com.bookstore.repository.UserRepository;
import com.bookstore.security.AuthService;
import com.bookstore.security.PasswordHasher;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {
    @Mock private UserRepository userRepository;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, "admin-user", 12);
    }

    private com.bookstore.domain.UserEntity user(String password) {
        var u = new com.bookstore.domain.UserEntity();
        u.setId("u1");
        u.setUsername("demo");
        u.setPassword(password);
        u.setPhone("010-00000000");
        u.setCellphone("13800000000");
        u.setEmail("demo@example.com");
        u.setAddress("演示地址");
        return u;
    }

    @Test
    void loginVerifiesPbKdf2AndIssuesTokenWithoutPassword() {
        String hash = PasswordHasher.hash("demo123456");
        when(userRepository.findByUsername("demo")).thenReturn(Optional.of(user(hash)));

        var result = authService.login(new LoginRequest("demo", "demo123456"));
        assertNotNull(result.token());
        assertEquals("demo", result.user().username());
        assertFalse(result.user().admin());
        assertNotNull(authService.authenticate(result.token()));

        assertEquals(401, assertThrows(BusinessException.class,
                () -> authService.login(new LoginRequest("demo", "wrong"))).getStatus());
        authService.logout(result.token());
        assertNull(authService.authenticate(result.token()));
    }

    @Test
    void legacyPlaintextLoginAutoUpgradesToHash() {
        var legacy = user("plain-old-password");
        when(userRepository.findByUsername("demo")).thenReturn(Optional.of(legacy));
        when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = authService.login(new LoginRequest("demo", "plain-old-password"));
        assertNotNull(result.token());
        ArgumentCaptor<com.bookstore.domain.UserEntity> captor =
                ArgumentCaptor.forClass(com.bookstore.domain.UserEntity.class);
        verify(userRepository).save(captor.capture());
        String upgraded = captor.getValue().getPassword();
        assertTrue(PasswordHasher.verify("plain-old-password", upgraded));
        assertFalse(PasswordHasher.isLegacy(upgraded));
    }

    @Test
    void registerHashesPasswordAndRejectsDuplicate() {
        RegisterRequest req = new RegisterRequest("newbie", "secret123",
                "010-11111111", "13900000000", "new@example.com", "演示地址 2 号");
        when(userRepository.findByUsername("newbie")).thenReturn(Optional.empty());
        when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = authService.register(req);
        assertNotNull(result.token());
        ArgumentCaptor<com.bookstore.domain.UserEntity> captor =
                ArgumentCaptor.forClass(com.bookstore.domain.UserEntity.class);
        verify(userRepository).save(captor.capture());
        assertTrue(PasswordHasher.verify("secret123", captor.getValue().getPassword()));

        when(userRepository.findByUsername("newbie")).thenReturn(Optional.of(user("hash")));
        assertEquals(409, assertThrows(BusinessException.class,
                () -> authService.register(req)).getStatus());
        verify(userRepository, times(1)).save(any()); // only the first registration
    }

    @Test
    void adminFlagOnlyForConfiguredUsernames() {
        var admin = user(PasswordHasher.hash("admin123"));
        admin.setUsername("admin-user");
        when(userRepository.findByUsername("admin-user"))
                .thenReturn(Optional.of(admin));
        var result = authService.login(new LoginRequest("admin-user", "admin123"));
        assertTrue(result.user().admin());
    }
}
