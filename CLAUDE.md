# Working rules for Belegwerk

Read `SPEC.md` (scope), `docs/ROADMAP.md` (what is done and deferred) and `docs/adr/` before changing anything.

## Layout

- `server/`: the only backend. Java 25, Maven wrapper (`./mvnw`). Packages: `engine` (validation,
  generation, detection; no DB), `archive`, `db`, `web` (HTTP API), `inbox`, `auth`.
- `web/`: React dashboard (Vite, TypeScript strict, Tailwind v4, i18next). Built into the server image.
- `scripts/fetch-kosit.sh`: pinned official KoSIT config and test suite. Run it before tests.
- `just` lists all tasks (`just --list`).

## Rules

- The KoSIT validator decides validity. Never add a rule that turns its "accept" into "reject" or
  the other way round. Own checks may only add hints (rule IDs prefixed `BW-`).
- Money is `BigDecimal` / `NUMERIC`, never float or double. Totals come from Mustang's
  `TransactionCalculator` so preview and XML agree.
- Parse untrusted XML only through `engine.Detect.parse` (DOCTYPE rejected) or KoSIT.
- Never log invoice contents, passwords or secrets. Synthetic fixtures only (`*.invalid` domains).
- Archive files are write-once. No code path deletes from the archive in this release.
- Tests first for validation, rounding, number sequences and the ledger. Never weaken a test to pass.
- All UI strings in `web/src/i18n/{de,en}.json`; German uses "Sie"; no emoji, no exclamation marks.
- Never guess legal or tax facts: link the source in `docs/COMPLIANCE.md` or mark "to verify".
- Conventional commits (`feat:`, `fix:`, `docs:`, `test:`, `refactor:`, `chore:`), one logical change each.
- Do not push or publish without explicit approval. Ask before anything hard to reverse or legally relevant.
- Look at UI changes in a real browser at 390, 1024 and 1440 px before calling them done.
