// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.auth;

import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

/** Password hashing (Argon2id), secret encryption at rest (ChaCha20-Poly1305), tokens, Ed25519 signing. */
public final class Crypto {
  private Crypto() {}

  private static final SecureRandom RNG = new SecureRandom();
  // OWASP 2024 minimum for Argon2id: m=19 MiB, t=2, p=1
  private static final int M = 19456, T = 2, P = 1;

  public static String hashPassword(String password) {
    byte[] salt = random(16);
    return "$argon2id$v=19$m=" + M + ",t=" + T + ",p=" + P + "$" + b64(salt) + "$" + b64(argon(password, salt, M, T, P));
  }

  public static boolean checkPassword(String password, String encoded) {
    try {
      String[] parts = encoded.split("\\$");
      String[] params = parts[3].split(",");
      int m = Integer.parseInt(params[0].substring(2)), t = Integer.parseInt(params[1].substring(2)), p = Integer.parseInt(params[2].substring(2));
      byte[] salt = Base64.getDecoder().decode(parts[4]);
      byte[] expected = Base64.getDecoder().decode(parts[5]);
      return MessageDigest.isEqual(expected, argon(password, salt, m, t, p));
    } catch (RuntimeException e) {
      return false;
    }
  }

  /** Runs a hash anyway when the user does not exist, so login timing does not reveal accounts. */
  public static void burnPasswordCheck(String password) { argon(password, new byte[16], M, T, P); }

  private static byte[] argon(String password, byte[] salt, int m, int t, int p) {
    var gen = new Argon2BytesGenerator();
    gen.init(new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
        .withSalt(salt).withMemoryAsKB(m).withIterations(t).withParallelism(p).build());
    byte[] out = new byte[32];
    gen.generateBytes(password.getBytes(StandardCharsets.UTF_8), out);
    return out;
  }

  /** 256-bit random token, URL-safe. */
  public static String token() { return Base64.getUrlEncoder().withoutPadding().encodeToString(random(32)); }

  // ChaCha20-Poly1305 with a random 96-bit nonce per message; output = nonce || ciphertext+tag.
  public static byte[] encrypt(byte[] key, String plaintext) {
    try {
      byte[] nonce = random(12);
      var c = Cipher.getInstance("ChaCha20-Poly1305");
      c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "ChaCha20"), new IvParameterSpec(nonce));
      byte[] ct = c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
      byte[] out = Arrays.copyOf(nonce, 12 + ct.length);
      System.arraycopy(ct, 0, out, 12, ct.length);
      return out;
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  public static String decrypt(byte[] key, byte[] box) {
    try {
      var c = Cipher.getInstance("ChaCha20-Poly1305");
      c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "ChaCha20"), new IvParameterSpec(Arrays.copyOf(box, 12)));
      return new String(c.doFinal(box, 12, box.length - 12), StandardCharsets.UTF_8);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Secret could not be decrypted (wrong BELEGWERK_MASTER_KEY?)", e);
    }
  }

  /** Loads the instance Ed25519 key from {@code dir}, creating it on first use. */
  public static KeyPair signingKey(Path dir) {
    try {
      Path priv = dir.resolve("signing-ed25519.key"), pub = dir.resolve("signing-ed25519.pub");
      var kf = KeyFactory.getInstance("Ed25519");
      if (Files.exists(priv)) {
        return new KeyPair(kf.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(pub))),
            kf.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(priv))));
      }
      Files.createDirectories(dir);
      KeyPair kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
      Files.write(pub, kp.getPublic().getEncoded());
      Files.write(priv, kp.getPrivate().getEncoded());
      priv.toFile().setReadable(false, false);
      priv.toFile().setReadable(true, true);
      return kp;
    } catch (Exception e) {
      throw new IllegalStateException("Signing key unavailable: " + e.getMessage(), e);
    }
  }

  public static byte[] sign(PrivateKey key, byte[] data) {
    try {
      var s = Signature.getInstance("Ed25519");
      s.initSign(key);
      s.update(data);
      return s.sign();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  public static boolean verify(byte[] publicKeyX509, byte[] data, byte[] sig) {
    try {
      PublicKey pk = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(publicKeyX509));
      var s = Signature.getInstance("Ed25519");
      s.initVerify(pk);
      s.update(data);
      return s.verify(sig);
    } catch (GeneralSecurityException e) {
      return false;
    }
  }

  static byte[] random(int n) {
    byte[] b = new byte[n];
    RNG.nextBytes(b);
    return b;
  }

  private static String b64(byte[] b) { return Base64.getEncoder().withoutPadding().encodeToString(b); }
}
