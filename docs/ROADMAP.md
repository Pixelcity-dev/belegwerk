# Roadmap

## Release 0.1 (this release)

Scope is `SPEC.md`. Acceptance: on a fresh machine, `docker compose up`, run setup, create an
invoice in the editor, finalise it, download XRechnung and ZUGFeRD files that the official
validator accepts, upload invoices into the inbox, approve them, see them archived, verify the
ledger, export an audit ZIP and verify it with the CLI.

Spikes (done 2026-12-12):

1. KoSIT validator in-process accepts all 86 instances of the official XRechnung 3.0.2 test suite
   (`CorpusTest`).
2. JSON → ZUGFeRD PDF/A-3 (EN 16931) passes veraPDF (via Mustang) and KoSIT; XRechnung CII and UBL
   pass KoSIT (`RoundTripTest`).
3. Hash-chained ledger with tamper detection (`ArchiveTest`).

## Deferred (with reason)

Built when a user needs it. Brief IDs in brackets.

| Item | Reason |
| --- | --- |
| Rust services, crates layout (2.1) | ADR 0001 |
| Passkeys | TOTP two-factor with recovery codes shipped; passkeys after real demand |
| API keys with scopes (P2), webhooks (P3) | Paid cloud feature (docs/EDITIONS.md), private module, not built |
| TypeScript and Python SDKs (P5), MCP server (P6) | Generate from `openapi.yaml` when needed |
| Plain-language explanations per rule (V2) | Needs reviewed texts for 200+ rules; official rule text is shown |
| Signed share links (V5), report PDF/CSV export (V4) | Report HTML view and JSON are available |
| XRechnung 4.0 preview (V8) | Not final; add when KoSIT publishes the configuration |
| Leitweg-ID requirement setting (V8) | KoSIT already enforces BR-DE-15 (buyer reference) |
| Allowances and charges, line discounts, attachments in the editor (C2) | Model supports adding them; editor does not yet |
| PDF template editor (C6), email sending (C8), CSV bulk import (C9) | Mustang's official visualisation is used for PDFs |
| Saved parties and CSV import (C7), supplier master data (I7) | Buyer is entered per invoice |
| UBL→CII conversion with loss list (R2), embed XML into an existing PDF (R3) | CII→UBL ships |
| DATEV export (I9) | Paid cloud feature, private module. Needs confirmed format details from the user first |
| Peppol transport stub (I10), built-in SMTP receiver (I11) | Interface without an implementation adds no value |
| S3 backend, Object Lock (A1) | Filesystem backend ships; S3 after the first operator asks |
| Deletion after retention, legal holds (A3) | Nothing is deletable in 0.1, which is the safe default |
| Verfahrensdokumentation generator (A6), backup/restore commands (A8) | `docs/OPERATIONS.md` documents pg_dump plus archive rsync |
| Analytics page, readiness view, instance analytics (5) | Paid cloud feature, private module; dashboard KPIs ship in the core |
| Notifications (P8), command palette (P7), help drawer (P11), feature flags (P12) | Not needed for the core job |
| Most settings in section 6 (templates, approval thresholds, OEM branding, license keys, telemetry) | Settings ship only for features that exist |
| Dark mode | Tokens are prepared; off |
| Visual regression baselines, k6 load tests, SBOM signing, CRA process doc | Release-hardening phase |

## Known gaps in 0.1

Kept current in `docs/PROGRESS.md`, together with the decisions that need the user.
