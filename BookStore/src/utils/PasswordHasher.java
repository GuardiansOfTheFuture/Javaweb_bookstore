package utils;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Base64;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Password storage: PBKDF2-HmacSHA256 with a per-user random salt.
 * Stored format: pbkdf2$<iterations>$<base64 salt>$<base64 hash>
 * Values without the prefix are legacy plaintext rows from before hashing
 * was introduced; they still verify (constant-time) so existing users can
 * log in, and the service layer upgrades them to a hash after login.
 * JDK-only, no extra dependency. Requires JDK 8+.
 */
public final class PasswordHasher {

	private static final String PREFIX = "pbkdf2$";
	private static final int ITERATIONS = 120000;
	private static final int SALT_BYTES = 16;
	private static final int KEY_BITS = 256;

	private PasswordHasher() {
	}

	public static String hash(String password) {
		if (password == null || password.length() == 0) {
			throw new IllegalArgumentException("password must not be empty");
		}
		byte[] salt = new byte[SALT_BYTES];
		new SecureRandom().nextBytes(salt);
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
			return MessageDigest.isEqual(toBytes(password), toBytes(stored));
		}
		try {
			String[] parts = stored.split("\\$");
			if (parts.length != 4) {
				return false;
			}
			int iterations = Integer.parseInt(parts[1]);
			byte[] salt = Base64.getDecoder().decode(parts[2]);
			byte[] expected = Base64.getDecoder().decode(parts[3]);
			byte[] actual = derive(password, salt, iterations);
			return MessageDigest.isEqual(expected, actual);
		} catch (RuntimeException e) {
			return false;
		}
	}

	private static byte[] derive(String password, byte[] salt, int iterations) {
		try {
			PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS);
			return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
					.generateSecret(spec).getEncoded();
		} catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
			throw new IllegalStateException("PBKDF2 unavailable", e);
		}
	}

	private static byte[] toBytes(String s) {
		try {
			return s.getBytes("UTF-8");
		} catch (java.io.UnsupportedEncodingException e) {
			throw new IllegalStateException(e);
		}
	}
}
