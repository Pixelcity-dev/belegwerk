// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk;

import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;

/** All configuration comes from environment variables, documented in .env.example. */
public record Config(
    String databaseUrl, String databaseUser, String databasePassword,
    Path dataDir, Path kositDir, Path webDir,
    int port, String baseUrl, boolean publicValidator, int maxUploadMb, boolean trustProxy,
    String sourceUrl, String upgradeUrl, byte[] masterKey) {

  public static Config fromEnv() { return from(System.getenv()); }

  static Config from(Map<String, String> env) {
    String key = env.get("BELEGWERK_MASTER_KEY");
    byte[] master = null;
    if (key != null && !key.isBlank()) {
      master = Base64.getDecoder().decode(key.strip());
      if (master.length != 32) throw new IllegalArgumentException("BELEGWERK_MASTER_KEY must be 32 bytes, base64 encoded (openssl rand -base64 32)");
    }
    return new Config(
        env.getOrDefault("BELEGWERK_DATABASE_URL", "jdbc:postgresql://localhost:5432/belegwerk"),
        env.getOrDefault("BELEGWERK_DATABASE_USER", "belegwerk"),
        env.getOrDefault("BELEGWERK_DATABASE_PASSWORD", ""),
        Path.of(env.getOrDefault("BELEGWERK_DATA_DIR", "data")),
        Path.of(env.getOrDefault("BELEGWERK_KOSIT_DIR", ".cache/kosit/config")),
        Path.of(env.getOrDefault("BELEGWERK_WEB_DIR", "web/dist")),
        Integer.parseInt(env.getOrDefault("BELEGWERK_PORT", "8080")),
        env.getOrDefault("BELEGWERK_BASE_URL", "http://localhost:8080"),
        !"false".equalsIgnoreCase(env.getOrDefault("BELEGWERK_PUBLIC_VALIDATOR", "true")),
        Integer.parseInt(env.getOrDefault("BELEGWERK_MAX_UPLOAD_MB", "10")),
        "true".equalsIgnoreCase(env.getOrDefault("BELEGWERK_TRUST_PROXY", "false")),
        env.getOrDefault("BELEGWERK_SOURCE_URL", ""),
        env.getOrDefault("BELEGWERK_UPGRADE_URL", ""),
        master);
  }

  public boolean secureCookies() { return baseUrl.startsWith("https://"); }

  public long maxUploadBytes() { return maxUploadMb * 1024L * 1024L; }
}
