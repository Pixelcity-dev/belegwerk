# Operations

## Components

| Service | Image | Data |
| --- | --- | --- |
| `db` | postgres:16-alpine | volume `db`: all metadata, ledger, audit log |
| `app` | belegwerk (this repository) | volume `data`: `archive/` (original files), `keys/` (Ed25519 signing key) |
| `caddy` | caddy:2-alpine | volume `caddy`: TLS certificates |

The app container runs as a non-root user with a read-only root filesystem; only `/data` and
`/tmp` are writable.

## Configuration

All settings are environment variables, documented in `.env.example`.

| Variable | Default | Notes |
| --- | --- | --- |
| `BELEGWERK_DATABASE_PASSWORD` | required | |
| `BELEGWERK_MASTER_KEY` | required for mailboxes | 32 bytes, base64. Encrypts IMAP passwords (ChaCha20-Poly1305). |
| `BELEGWERK_BASE_URL` | `http://localhost` | With `https://`, cookies are `Secure` and HSTS is sent. |
| `BELEGWERK_SITE` | `:80` | Caddy site address; a domain name enables automatic HTTPS. |
| `BELEGWERK_SOURCE_URL` | empty | Source link in the sidebar (AGPL-3.0 section 13). |
| `BELEGWERK_UPGRADE_URL` | empty | Cloud address for the quiet upgrade notice (community edition only; hidden when empty). |
| `BELEGWERK_PUBLIC_VALIDATOR` | `true` | `false` disables `/pruefen` for visitors without an account. |
| `BELEGWERK_MAX_UPLOAD_MB` | `10` | Per file. |

## Production checklist

1. A server with 2 vCPU, 4 GB RAM and SSD storage is enough for a small company. The JVM uses about
   0.5 to 1 GB.
2. Point DNS at the server, then set `BELEGWERK_SITE=rechnungen.example.de` and
   `BELEGWERK_BASE_URL=https://rechnungen.example.de`.
3. Store `.env` with mode 600. Keep a copy of `BELEGWERK_MASTER_KEY` and of `data/keys/` in your
   password manager, separately from the backups.
4. Firewall: allow only 22, 80 and 443.
5. Set `BELEGWERK_SOURCE_URL` if you run a modified version.
6. Run `doctor` (see below) after every change.

## Backup

Back up both the database and the `data` volume, at the same point in time and at least daily. Keep
a copy off-site, at a second provider.

```sh
mkdir -p backup
docker compose exec -T db pg_dump -U belegwerk -Fc belegwerk > backup/belegwerk-$(date +%F).dump
docker run --rm -v bw_data:/data -v "$PWD/backup":/backup alpine \
  tar czf /backup/belegwerk-data-$(date +%F).tgz -C /data .
```

The volume name is `<project>_data`, where the project name is the directory name (here `bw`).
Check it with `docker volume ls`. After restoring, use **Archiv → Integrität prüfen**: it re-hashes
every file and the ledger, so a damaged backup shows up immediately.

## Restore

```sh
docker compose down
docker compose up -d db
docker compose exec -T db pg_restore -U belegwerk -d belegwerk --clean --if-exists < backup/belegwerk-DATE.dump
docker run --rm -v bw_data:/data -v "$PWD/backup":/backup alpine sh -c "rm -rf /data/* && tar xzf /backup/belegwerk-data-DATE.tgz -C /data"
docker compose up -d
docker compose exec app java -jar /opt/belegwerk/belegwerk.jar doctor
```

## Upgrade

```sh
# take a backup first (see above)
git pull
docker compose build app && docker compose up -d app
docker compose exec app java -jar /opt/belegwerk/belegwerk.jar doctor
```

Database migrations (Flyway, `server/src/main/resources/db/migration`) run automatically on start.
Migrations are never edited after release; every change is a new file.

## Updating the official validation rules

KoSIT publishes new XRechnung validator configurations a few times a year. The version is pinned in
`scripts/fetch-kosit.sh` (tag and SHA-256). To update it, change the tag and checksums, run the test
suite (the golden corpus test must stay green), update `docs/COMPLIANCE.md`, and rebuild the image.

## Monitoring

- `GET /api/health` returns status, version, validator configuration and database reachability.
  The container health check uses it.
- Logs go to stdout (`docker compose logs app`). Invoice contents and passwords are never logged.
- Every night (and on demand under **Archiv**) the archive integrity check runs. A failure is
  recorded in the audit log, shown on the dashboard, and logged at ERROR level with "archive
  integrity check failed"; alert on that line.

## Troubleshooting

| Symptom | Cause and fix |
| --- | --- |
| `doctor` reports `validator FAIL` | KoSIT configuration missing; rebuild the image. |
| Mailbox shows an error | The text is the IMAP server's answer. Check host, port, TLS and password. Messages with an attachment above the upload limit are left unread on purpose. |
| "master key missing" when adding a mailbox | Set `BELEGWERK_MASTER_KEY` and restart `app`. |
| Finalising is refused with a report | The official validator found errors. Nothing was numbered or stored; fix the listed fields. |
| PDF rendering hangs when the CLI runs from `/` or a huge directory | Mustang's PDF renderer scans the working directory for fonts. Run the CLI from a small directory. The image already does this. |
