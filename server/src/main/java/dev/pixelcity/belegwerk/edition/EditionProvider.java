// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.edition;

/** Implemented by the proprietary cloud module; registered in META-INF/services/dev.pixelcity.belegwerk.edition.EditionProvider. */
public interface EditionProvider {
  Edition edition();
}
