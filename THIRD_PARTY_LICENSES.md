# Third-party licences

All are compatible with AGPL-3.0-only. Versions are pinned in `server/pom.xml`,
`web/pnpm-lock.yaml` and `scripts/fetch-kosit.sh`.

## Server (bundled in the jar or image)

| Component | Licence |
| --- | --- |
| KoSIT validator (org.kosit:validator 1.6.3) | Apache-2.0 |
| KoSIT XRechnung validator configuration 3.0.2 (2026-08-31), incl. CEN EN 16931 schematron | Apache-2.0 |
| Mustangproject library and validator 2.27.0 | Apache-2.0 |
| veraPDF (via Mustang) | GPL-3.0-or-later OR MPL-2.0 (used under MPL-2.0) |
| Apache PDFBox, FOP, Batik, Commons | Apache-2.0 |
| Saxon-HE 12 | MPL-2.0 |
| Javalin 7 | Apache-2.0 |
| Eclipse Jetty 12 | Apache-2.0 OR EPL-2.0 (used under Apache-2.0) |
| Jackson | Apache-2.0 |
| PostgreSQL JDBC driver | BSD-2-Clause |
| HikariCP | Apache-2.0 |
| Flyway Community | Apache-2.0 |
| Bouncy Castle (Argon2id) | MIT |
| Eclipse Angus Mail | EPL-2.0 OR GPL-2.0-with-classpath-exception OR BSD-3-Clause (EDL 1.0) (used under BSD-3-Clause) |
| SLF4J | MIT |
| Source Sans Pro font (inside Mustang, embedded in rendered PDFs) | OFL-1.1 |

## Web (bundled in the dashboard)

| Component | Licence |
| --- | --- |
| React, React DOM | MIT |
| TanStack Router, TanStack Query | MIT |
| i18next, react-i18next | MIT |
| Recharts | MIT |
| lucide-react | ISC |
| Tailwind CSS | MIT |
| Geist, Geist Mono (Vercel, self-hosted) | OFL-1.1 |

## Test only (not distributed)

JUnit 5 (EPL-2.0), Testcontainers (MIT), GreenMail (Apache-2.0), Playwright (Apache-2.0),
axe-core (MPL-2.0), Vitest (MIT), XRechnung test suite (Apache-2.0).
