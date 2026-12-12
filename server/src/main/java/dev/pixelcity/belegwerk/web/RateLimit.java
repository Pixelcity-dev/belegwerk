// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.web;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Fixed-window counter per key.
 * shortcut: in-memory, per process; move to Postgres or a shared store when running more than one instance.
 */
public final class RateLimit {
  private final int limit;
  private final long windowMs;
  private final ConcurrentHashMap<String, long[]> windows = new ConcurrentHashMap<>();

  public RateLimit(int limit, long windowMs) {
    this.limit = limit;
    this.windowMs = windowMs;
  }

  /** Returns true if the request is allowed. */
  public boolean allow(String key) {
    long now = System.currentTimeMillis();
    if (windows.size() > 50_000) windows.entrySet().removeIf(e -> now - e.getValue()[0] > windowMs);
    long[] w = windows.compute(key, (k, v) -> v == null || now - v[0] > windowMs ? new long[]{now, 1} : new long[]{v[0], v[1] + 1});
    return w[1] <= limit;
  }
}
