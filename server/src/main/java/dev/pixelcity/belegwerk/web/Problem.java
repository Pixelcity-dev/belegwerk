// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.web;

import java.util.Map;

/**
 * An RFC 9457 problem. {@code code} is a stable key the UI translates (web/src/i18n); {@code detail}
 * is English for API users.
 */
public final class Problem extends RuntimeException {
  public final int status;
  public final String code;
  public final Map<String, ?> extra;

  public Problem(int status, String code, String detail) { this(status, code, detail, Map.of()); }

  public Problem(int status, String code, String detail, Map<String, ?> extra) {
    super(detail);
    this.status = status;
    this.code = code;
    this.extra = extra;
  }

  public static Problem notFound() { return new Problem(404, "not_found", "Not found"); }

  public static Problem forbidden(String permission) {
    return new Problem(403, "forbidden", "Your role does not allow this (" + permission + ")", Map.of("permission", permission));
  }

  public static Problem bad(String code, String detail) { return new Problem(400, code, detail); }
}
