package utils;

/** Plain-main test (no test framework in this project); run by CI. */
public class PasswordHasherTest {
	public static void main(String[] args) {
		String stored = PasswordHasher.hash("s3cret!");
		check(stored.startsWith("pbkdf2$"), "hash has pbkdf2 prefix");
		check(!stored.contains("s3cret!"), "hash does not contain plaintext");
		check(stored.length() <= 255, "hash fits varchar(255)");
		check(PasswordHasher.verify("s3cret!", stored), "correct password verifies");
		check(!PasswordHasher.verify("wrong", stored), "wrong password rejected");
		check(!PasswordHasher.isLegacy(stored), "new hash is not legacy");
		check(!PasswordHasher.hash("s3cret!").equals(stored), "salt is random per hash");
		// Legacy plaintext rows still verify so old users can log in and be upgraded.
		check(PasswordHasher.isLegacy("oldplain"), "plaintext detected as legacy");
		check(PasswordHasher.verify("oldplain", "oldplain"), "legacy plaintext verifies");
		check(!PasswordHasher.verify("nope", "oldplain"), "legacy wrong password rejected");
		check(!PasswordHasher.verify(null, stored), "null password rejected");
		check(!PasswordHasher.verify("x", null), "null stored rejected");
		check(!PasswordHasher.verify("x", "pbkdf2$garbage"), "malformed hash rejected");
		boolean threw = false;
		try { PasswordHasher.hash(""); } catch (IllegalArgumentException e) { threw = true; }
		check(threw, "empty password cannot be hashed");
		System.out.println("PasswordHasherTest: all checks passed");
	}

	private static void check(boolean cond, String name) {
		if (!cond) {
			throw new AssertionError("FAILED: " + name);
		}
		System.out.println("ok - " + name);
	}
}
