# Progress

Last update: 2026-12-12

## Done (release 0.1)

| Area | State | Verified by |
| --- | --- | --- |
| Validation (V1, V2, V3, V4, V6, V7, V8 warnings-as-errors) | done | `CorpusTest`: all 86 official KoSIT XRechnung 3.0.2 instances accepted; broken, XXE, MINIMUM, plain PDF and text cases rejected correctly |
| Creation (C1, C2, C3, C4, C5) | done | `RoundTripTest`: XRechnung CII and UBL, credit note and ZUGFeRD PDF/A-3 pass KoSIT and veraPDF; exact totals; `ApiTest`: gap-free numbers with 6 parallel finalisations |
| Read and convert (R1, R2 CII→UBL, R4) | done | `ApiTest`, browser |
| Receive (I1, I2, I3, I4, I5, I6, I8) | done | `InboxTest` (GreenMail IMAP), `ApiTest` (dedup, four-eyes with two users) |
| Archive (A1, A2, A3 without deletion, A4, A5, A7 partial) | done | `ArchiveTest` (tamper detection, append-only triggers), export verified by CLI |
| Platform (P1, P4, P9, P10) | done | `ApiTest`, CLI, browser |
| UI: dashboard, invoices, editor, inbox, validator (public too), archive, audit log, settings | done | Playwright + axe at 1440, 1024 and 390 px: no violations |
| Design tokens, contrast, i18n de/en, Geist fonts | done | `pnpm lint` (contrast and catalogue check) |
| Two-factor login (TOTP, recovery codes) | done | `TotpTest`, `ApiTest`, browser test |
| Responsive: no overflow on any page at 320 to 1440 px | done | `responsive.spec.ts` |
| Admin interface for operators; quiet upgrade notice | done | `ApiTest` (403 for non-operators, audited actions), browser |
| Editions: community limits, cloud plug-in point, Plan page | done | `EditionTest`, `ApiTest` (402 at the limit, reading still works), plug-in jar verified in the image; see `docs/EDITIONS.md` |
| Packaging | done | `docker compose up` from scratch, doctor ok, finalise and export inside the container |
| Backup and restore | drill executed 2026-12-12 | `docs/OPERATIONS.md` commands run on the compose stack; integrity check ok after restore |

Test count: 132 backend tests; 8 browser tests (axe on 12 pages × 3 widths, create/finalise/credit note, inbox upload/approve/reject, validator, settings, two-factor login). Run them against a running instance: `just e2e`.

## Known gaps

- PDF parsing runs in the main process; there is no memory cap per file.
- Validation issues show the official rule text (mostly English for EN 16931, German for the
  XRechnung rules), without a hand-written plain-language explanation.
- The CLI renders PDFs slowly when started from `/` or a large directory (see `docs/OPERATIONS.md`).
- Dates in `<input type="date">` follow the browser's locale, not the app language.
- The rate limiter is in memory; run one app instance.
- The login rate limit (20 per 10 minutes per IP) also applies to automated tests; the e2e suite signs in once per run.
- No CI run yet: `.github/workflows/ci.yml` exists, but nothing has been pushed to a remote.
- Everything listed under "Deferred" in `docs/ROADMAP.md`.

## Decisions needing the user

### Decided (2026-12-14)

- **Closed beta, companies only.** The first beta is limited to companies. Nothing is published for private users yet.
- **Community limits confirmed:** 3 members, 50 invoices per month, 1 mailbox, 1 organisation (`Edition.COMMUNITY`). Have a lawyer review `docs/EDITIONS.md` before the first public release.
- **Security contact:** service@pixelcity.dev (written into `SECURITY.md`).
- **Legal dates, first pass:** `docs/COMPLIANCE.md` was checked on 2026-12-14 against trade and association sources. The ZUGFeRD version was corrected to 2.5.2 / Factur-X 1.09.2. The 2027 issuing date is still open: the ZDH asks to move it to 1 January 2028, and that is not decided. Re-check against the BMF and the law text before release.

### Open

1. **Contract / data processing agreement (AVV).** Not decided yet.
2. **Contributor License Agreement.** The brief asks for a CLA so that an OEM licence can be offered later. A CLA is a legal document; have a lawyer write or review it. Until then, CONTRIBUTING.md says that external contributions are not accepted.
3. **DATEV export.** Please confirm the target format (EXTF booking batch version, account length, required columns) before it is built.
4. **XRechnung 4.0.** Not yet checked against KoSIT. Not supported yet.
5. **Commit signing.** These local commits are unsigned because the GPG pinentry timed out. Re-sign them before pushing if your workflow requires it, e.g. `git rebase --exec 'git commit --amend --no-edit -S' --root`.

## Server mail (C8)

Operators configure one instance-wide SMTP server under Verwaltung (`/admin`): host, port, encryption
(none, STARTTLS, TLS), credentials (password encrypted with the master key, never returned by the API),
sender, enable switch and a test send that also works on an unsaved form. Finalised invoices can then be
emailed to the buyer with the archived PDF attached (`POST /orgs/{org}/invoices/{id}/send-email`); a
finalised invoice moves to Sent, and every send is audited (`invoice.emailed`). Backend tests: 138.
Verified in a browser against a disposable GreenMail server. Not built: editable subject/body
templates and a send log (rest of C8), per-organisation SMTP.

## Next

1. Owner-enforced two-factor for all members; QR code in the 2FA setup.
2. API keys with scopes, then webhooks.
3. Saved customers (parties) in the editor.
4. Plain-language explanations for the 30 most frequent rule IDs.
