# Belegwerk

> **Beta.** Belegwerk is in beta. Features and the interface may still change. Back up your data
> regularly and read [docs/OPERATIONS.md](docs/OPERATIONS.md) before you run it for real invoices.

**Belegwerk by Pixelcity** is an open-source engine for German and EU electronic invoices
(*E-Rechnung*). It validates, creates, receives and archives XRechnung and ZUGFeRD invoices. It is
self-hosted and deploys as a single Docker Compose stack.

- **Validate** XRechnung (UBL, CII) and ZUGFeRD / Factur-X with the official KoSIT validator. Reports
  show the official rule IDs. A public validator page works without an account.
- **Create** invoices in a web editor. Totals update live, and the official validator checks the
  invoice before it is finalised. Each invoice gets a gap-free number and is produced as both an
  XRechnung XML and a ZUGFeRD PDF/A-3.
- **Receive** invoices by upload, ZIP or IMAP mailbox. Every file is validated, de-duplicated and
  archived. Approval supports an optional four-eyes rule.
- **Archive** originals unchanged in write-once storage with a hash-chained ledger, a daily
  integrity check, and a signed audit export that auditors can verify offline.
- **Audit** every relevant action in an append-only, hash-chained log.

The interface is available in German (default) and English. Nothing leaves your server: there are
no trackers, no CDNs and no telemetry.

Belegwerk is designed to support GoBD-conformant archiving. It is not certified and gives no tax
advice. See [docs/COMPLIANCE.md](docs/COMPLIANCE.md).

## Screenshots

Screenshots of a demo instance (fictional company and customer, `.invalid` addresses).

![Dashboard with validation status and activity](docs/screenshots/dashboard.png)

![Outgoing invoice with XRechnung, ZUGFeRD and readable view](docs/screenshots/invoice.png)

![Archive with integrity status, hash chain and export](docs/screenshots/archive.png)

![Administration with the SMTP mail settings](docs/screenshots/administration.png)

## Quickstart (Docker)

Requirements: Docker with Compose v2. Ports 80 and 443 must be free.

```sh
git clone <this repository> belegwerk && cd belegwerk
cp .env.example .env
# fill in the two required values:
sed -i "s|^BELEGWERK_DATABASE_PASSWORD=.*|BELEGWERK_DATABASE_PASSWORD=$(openssl rand -hex 24)|" .env
sed -i "s|^BELEGWERK_MASTER_KEY=.*|BELEGWERK_MASTER_KEY=$(openssl rand -base64 32)|" .env
docker compose up -d
```

Open http://localhost. The setup wizard creates the owner account and the organisation, and then
checks a sample invoice live with the official validator. For production, set `BELEGWERK_SITE` to
your domain and `BELEGWERK_BASE_URL` to `https://your-domain`; Caddy then obtains a certificate
automatically. See [docs/OPERATIONS.md](docs/OPERATIONS.md) for backup, upgrade and hardening.

Check an installation:

```sh
docker compose exec app java -jar /opt/belegwerk/belegwerk.jar doctor
```

## Command line

The server jar is also the CLI. It validates offline, without a running server:

```sh
belegwerk validate [--json] [--strict] invoice.xml invoice.pdf invoices.zip
belegwerk create --format cii|ubl|zugferd [--out FILE] invoice.json
belegwerk convert --to ubl in-cii.xml out-ubl.xml
belegwerk verify-export belegwerk-audit-export.zip
belegwerk doctor
```

Exit codes: `0` valid or ok, `1` invalid or check failed, `2` usage or system error. Inside the
container, run it as `docker compose exec app java -jar /opt/belegwerk/belegwerk.jar <command>`.
Locally, set `BELEGWERK_KOSIT_DIR` to the KoSIT configuration fetched by
`scripts/fetch-kosit.sh`. The invoice JSON format is described in [docs/API.md](docs/API.md).

## Development

Requirements: Java 25, Node 22 or newer with pnpm, and Docker (for tests and Postgres).

```sh
scripts/fetch-kosit.sh                 # official KoSIT config and test suite, checksum-pinned
cd server && ./mvnw test               # 128 tests: official corpus, round trips, API, IMAP, archive
cd web && pnpm install && pnpm lint && pnpm typecheck && pnpm build
cd web && pnpm exec playwright test    # axe checks against a running instance (BELEGWERK_URL)
```

`justfile` collects these commands (`just --list`). Working rules are in [CLAUDE.md](CLAUDE.md),
the scope is in [SPEC.md](SPEC.md), and the state of the project is in
[docs/PROGRESS.md](docs/PROGRESS.md).

## Documentation

| Document | Content |
| --- | --- |
| [docs/user-guide/de.md](docs/user-guide/de.md), [en.md](docs/user-guide/en.md) | Using Belegwerk |
| [docs/OPERATIONS.md](docs/OPERATIONS.md) | Install, upgrade, backup, restore, monitoring, hardening |
| [docs/API.md](docs/API.md) | REST API and the invoice JSON format |
| [docs/COMPLIANCE.md](docs/COMPLIANCE.md) | Standards, versions, dates, what is and is not claimed |
| [docs/PERMISSIONS.md](docs/PERMISSIONS.md) | Roles and permissions |
| [docs/THREAT_MODEL.md](docs/THREAT_MODEL.md), [SECURITY.md](SECURITY.md) | Security |
| [docs/PRIVACY.md](docs/PRIVACY.md) | Personal data and DSGVO |
| [docs/DESIGN.md](docs/DESIGN.md), [docs/A11Y.md](docs/A11Y.md) | Design system and accessibility |
| [docs/adr/](docs/adr/) | Architecture decisions |

## Editions

This repository is the complete open-source core with community limits (3 members, 50 invoices per
month, 1 mailbox). The hosted cloud by Pixelcity has no limits and adds paid features. See
[docs/EDITIONS.md](docs/EDITIONS.md).

## Licence

Belegwerk is licensed under AGPL-3.0-only ([LICENSE](LICENSE)). Third-party components are listed
in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md). If you run a modified version for other
people, AGPL-3.0 section 13 requires you to offer them its source; set `BELEGWERK_SOURCE_URL` so the
sidebar links to it.
