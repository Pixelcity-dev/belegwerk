// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.engine;

import java.nio.file.Path;

public final class TestEnv {
  private static Validator validator;

  public static synchronized Validator validator() {
    if (validator == null) validator = new Validator(Path.of(System.getProperty("kosit.config.dir")));
    return validator;
  }
}
