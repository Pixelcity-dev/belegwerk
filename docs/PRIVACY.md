# Privacy (DSGVO)

Belegwerk is self-hosted. The operator is the controller; nothing is sent to Pixelcity or any third
party. There is no telemetry, no tracking, and no external fonts or scripts.

## Personal data processed

| Data | Where | Purpose | Retention |
| --- | --- | --- | --- |
| Users: name, email, password hash (Argon2id), language | `users` | Sign-in | Until the account is deleted by the operator |
| Sessions: IP address, user agent | `sessions` | Security, "active sessions" list | 12 hours; expired rows are removed daily |
| Audit log: actor name and email, IP address, action | `audit_log` | Traceability (GoBD) | Kept; append-only |
| Invoice contents: names, addresses, contact persons of business partners | archive files, `invoices_*` | Invoicing and archiving obligations | At least the configured retention period; not deletable in 0.1 |
| Public validator uploads | memory only | Validation | Discarded after the response; never stored or logged |
| IMAP credentials | `mailboxes`, encrypted | Fetching invoices | Until the mailbox is deleted |

## Notes for operators

- Invoice archives fall under statutory retention duties, which generally take precedence over
  deletion requests for the duration of the retention period. Please confirm with your adviser.
- A data processing agreement (AVV) template and an organisation-wide export tool are not part of
  0.1 (see `docs/ROADMAP.md`).
