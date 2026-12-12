# Threat model

## Assets

1. Archived originals (invoices, which are tax documents): integrity and availability for the retention period.
2. Invoice and business data in the database: confidentiality.
3. Credentials: user passwords, sessions, IMAP passwords, the master key, the Ed25519 signing key.
4. The audit log and the ledger: integrity.

## Actors

- Anonymous internet users (public validator, login page).
- Members with each role, including a malicious or compromised account.
- Suppliers sending invoices by mail: untrusted file content.
- The operator with shell access, and a database-only attacker.

## Entry points and mitigations

| Entry point | Threat | Mitigation | Verified by |
| --- | --- | --- | --- |
| XML upload, mail attachment | XXE, entity expansion | DOCTYPE rejected before any parser (`Detect.parse`); KoSIT uses a hardened Saxon | `CorpusTest.doctypeIsRejected...` |
| ZIP upload | zip bomb, zip slip, file-count DoS | Every entry read with a byte bound, total and count limits; names used for display only | `InboxTest.zipBomb...`, `zipEntryNames...` |
| PDF upload | parser bugs | PDFBox/veraPDF in-process with upload size limit. *Gap: no separate process or memory cap per file.* | |
| Login | credential stuffing, enumeration, stolen password | Argon2id (m=19 MiB, t=2), per-IP rate limit, lockout after 10 failures (wrong codes count too), constant work for unknown users, generic error; optional TOTP with single-use time steps and recovery codes, secret encrypted with the master key | `ApiTest`, `TotpTest` (RFC 6238 vectors) |
| Session cookie | theft, CSRF | HttpOnly, SameSite=Lax, Secure on https; `X-Belegwerk-Request` header required on unsafe methods; sessions rotated on password and role change | `ApiTest.csrfHeaderIsRequired` |
| API, all roles | privilege escalation, cross-organisation access | Membership and permission checked per request; other organisations return 404; owner role guarded | `ApiTest.rolesAreEnforced`, `PermissionsDocTest` |
| Public validator | abuse, data retention | 30 requests per hour per IP, size cap, in memory only, nothing logged; can be disabled | `ApiTest.publicValidatorNeedsNoLogin` |
| Readable invoice view | script injection from supplier XML | Rendered HTML is served with `CSP: sandbox; default-src 'none'` in a sandboxed iframe | manual |
| Web app | XSS, clickjacking | Strict CSP without inline scripts, `frame-ancestors 'none'`, nosniff, same-origin referrer | headers in `Api.securityHeaders` |
| Archive files | silent modification | Content addressing, read-only files, hash re-check on every read and nightly, hash-chained ledger | `ArchiveTest.modifiedFileIsDetected` |
| Database (direct SQL) | rewriting history | Triggers forbid UPDATE and DELETE on `audit_log`, `archive_ledger` and DELETE on `documents`; chain verification detects rewrites that bypass triggers | `ArchiveTest.ledgerAndDocumentsCannotBeChangedBySql` |
| Audit export | forged or altered export | Ed25519-signed summary over SHA256SUMS and ledger head; `verify-export` checks everything | `ApiTest.archiveVerifiesAndExportRoundTrips` |
| IMAP passwords at rest | database leak | ChaCha20-Poly1305 with the master key from the environment | `PermissionsDocTest.passwordsAndSecretsRoundTrip` |

## Residual risks and known gaps

- An operator with root on the host can replace both a file and the whole chain consistently. An
  external anchor (for example storing the ledger head with a second party, or object lock) is not
  implemented yet.
- Rate limits are in memory, per process.
- Two-factor (TOTP) is optional per user; there is no way for an owner to require it for all members yet. The setup shows the key for manual entry, without a QR code.
- The signing key's fingerprint must be compared out of band; the export carries its own public key.
