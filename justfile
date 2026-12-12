# Belegwerk tasks. `just --list` shows them all.

# fetch the pinned official KoSIT configuration and test suite
kosit:
    scripts/fetch-kosit.sh

# backend tests (needs Docker for PostgreSQL and the KoSIT files)
test-server: kosit
    cd server && ./mvnw -B test

# web gates: i18n and contrast check, typecheck, build
check-web:
    cd web && pnpm install --frozen-lockfile && pnpm lint && pnpm typecheck && pnpm build

# accessibility checks against a running instance
# needs a running instance and an account; defaults match the README setup
e2e url="http://localhost":
    cd web && BELEGWERK_URL={{url}} pnpm exec playwright test

# all gates
check: test-server check-web

# build and start the full stack
up:
    docker compose up -d --build

# configuration, database, validator and storage check inside the stack
doctor:
    docker compose exec app java -jar /opt/belegwerk/belegwerk.jar doctor
