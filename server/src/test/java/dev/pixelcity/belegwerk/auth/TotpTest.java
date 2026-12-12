// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.auth;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class TotpTest {
  static final byte[] RFC_KEY = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

  @Test
  void matchesRfc6238Vectors() {
    // RFC 6238 appendix B gives 8 digits; the 6-digit code is the last 6 of them
    assertEquals("287082", Totp.code(RFC_KEY, 59 / 30));
    assertEquals("081804", Totp.code(RFC_KEY, 1111111109L / 30));
    assertEquals("050471", Totp.code(RFC_KEY, 1111111111L / 30));
  }

  @Test
  void base32RoundTripsAndVerifiesWithDrift() {
    String secret = Totp.encode(RFC_KEY);
    assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", secret);
    assertArrayEquals(RFC_KEY, Totp.decode(secret));
    Instant now = Instant.ofEpochSecond(1111111109L);
    assertEquals(1111111109L / 30, Totp.verify(secret, "081804", now));
    assertEquals(1111111109L / 30 - 1, Totp.verify(secret, Totp.code(RFC_KEY, 1111111109L / 30 - 1), now));
    assertEquals(-1, Totp.verify(secret, Totp.code(RFC_KEY, 1111111109L / 30 + 3), now), "more than one step of drift is rejected");
  }

  @Test
  void uriIsAuthenticatorCompatible() {
    assertEquals("otpauth://totp/Belegwerk:erika%40beispiel.invalid?secret=ABC&issuer=Belegwerk", Totp.uri("Belegwerk", "erika@beispiel.invalid", "ABC"));
  }
}
