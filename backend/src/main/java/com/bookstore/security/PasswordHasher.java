package com.bookstore.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Drop-in compatible with legacy utils.PasswordHasher:
 *   pbkdf2$&lt;iterations&gt;$&lt;base64 salt&gt;$&lt;base64 derived key&gt;
 * PBKDF2-HmacSHA256, 120000 iterations, 16-byte random salt, 256-bit key.
 * Plaintext rows (no prefix) are legacy and verify in constant time so they
 * can be transparently upgraded on the user's next successful login.
 */
public final class PasswordHasher {
    private static final String PREFIX = "pbkdf2$";
    private static final int ITERATIONS = 120000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 时序对齐用的 dummy 哈希：格式与真实哈希一致（同迭代次数），盐为固定
     * 字节、派生值为全零，不对应任何真实口令。用户名不存在时对它跑一次
     * 完整校验再抛 401，避免「查无此人立刻返回、口令错误跑几十毫秒
     * PBKDF2」的耗时差被用来枚举用户名是否存在。
     */
    private static final String DUMMY_HASH =
            PREFIX + ITERATIONS + "$AAECAwQFBgcICQoLDA0ODw==$"
                    + "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private PasswordHasher() {}

    public static String hash(String password) {
        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException("密码不能为空");
        }
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        byte[] derived = derive(password, salt, ITERATIONS);
        return PREFIX + ITERATIONS + "$"
                + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(derived);
    }

    public static boolean isLegacy(String stored) {
        return stored == null || !stored.startsWith(PREFIX);
    }

    public static boolean verify(String password, String stored) {
        if (password == null || stored == null) {
            return false;
        }
        if (isLegacy(stored)) {
            return MessageDigest.isEqual(
                    password.getBytes(StandardCharsets.UTF_8),
                    stored.getBytes(StandardCharsets.UTF_8));
        }
        try {
            String[] parts = stored.split("\\$");
            if (parts.length != 4) {
                return false;
            }
            int iterations = Integer.parseInt(parts[1]);
            if (iterations <= 0 || iterations > 1_000_000) {
                return false;
            }
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expected = Base64.getDecoder().decode(parts[3]);
            return MessageDigest.isEqual(expected, derive(password, salt, iterations));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * 对 dummy 哈希跑一次完整 PBKDF2 校验（结果恒为 false，调用方丢弃）。
     * 仅供登录查无此人时对齐响应耗时；空口令用占位串代替，保证仍走满
     * 迭代而不是快速返回。
     */
    public static boolean verifyAgainstDummy(String password) {
        String candidate = password == null || password.isEmpty() ? "dummy" : password;
        return verify(candidate, DUMMY_HASH);
    }

    private static byte[] derive(String password, byte[] salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("PBKDF2 unavailable", e);
        }
    }
}
