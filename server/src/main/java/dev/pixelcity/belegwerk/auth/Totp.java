// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.auth;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;

/** RFC 6238 time-based one-time passwords: HMAC-SHA1, 30 second steps, 6 digits. */
public final class Totp {
  private Totp() {}

  private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

  public static String newSecret() { return encode(Crypto.random(20)); }

  public static String code(byte[] key, long step) {
    try {
      var mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(key, "HmacSHA1"));
      byte[] h = mac.doFinal(java.nio.ByteBuffer.allocate(8).putLong(step).array());
      int o = h[h.length - 1] & 0xf;
      int bin = ((h[o] & 0x7f) << 24) | ((h[o + 1] & 0xff) << 16) | ((h[o + 2] & 0xff) << 8) | (h[o + 3] & 0xff);
      return String.format("%06d", bin % 1_000_000);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Returns the matching time step (accepting one step of clock drift either way) or -1. */
  public static long verify(String base32Secret, String code, Instant now) {
    byte[] key = decode(base32Secret);
    long current = now.getEpochSecond() / 30;
    for (long d = -1; d <= 1; d++) {
      if (MessageDigest.isEqual(code(key, current + d).getBytes(StandardCharsets.US_ASCII), code.getBytes(StandardCharsets.US_ASCII))) return current + d;
    }
    return -1;
  }

  public static String uri(String issuer, String account, String secret) {
    String label = enc(issuer) + ":" + enc(account);
    return "otpauth://totp/" + label + "?secret=" + secret + "&issuer=" + enc(issuer);
  }

  private static String enc(String v) { return URLEncoder.encode(v, StandardCharsets.UTF_8).replace("+", "%20"); }

  public static String encode(byte[] b) {
    var sb = new StringBuilder();
    int buf = 0, bits = 0;
    for (byte x : b) {
      buf = (buf << 8) | (x & 0xff);
      bits += 8;
      while (bits >= 5) { sb.append(ALPHABET.charAt((buf >> (bits - 5)) & 31)); bits -= 5; }
    }
    if (bits > 0) sb.append(ALPHABET.charAt((buf << (5 - bits)) & 31));
    return sb.toString();
  }

  public static byte[] decode(String s) {
    var out = new java.io.ByteArrayOutputStream();
    int buf = 0, bits = 0;
    for (char c : s.toUpperCase().replace(" ", "").toCharArray()) {
      int v = ALPHABET.indexOf(c);
      if (v < 0) throw new IllegalArgumentException("not base32");
      buf = (buf << 5) | v;
      bits += 5;
      if (bits >= 8) { out.write((buf >> (bits - 8)) & 0xff); bits -= 8; }
    }
    return out.toByteArray();
  }
}
