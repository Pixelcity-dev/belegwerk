# 0002: First release covers the core e-invoice job only

- Status: accepted
- Date: 2026-12-12

## Context

The brief lists roughly 50 features, 60 settings, 11 analytics charts, two SDKs, an MCP server,
OEM licensing and CRA paperwork. Attempting all of it at once would leave many half-finished areas,
which contradicts the "no placeholder screens" rule.

## Decision

Ship what the 2027/2028 obligations require: validate, create, receive, archive, audit, with roles
and a German/English UI. Everything else is listed in `docs/ROADMAP.md` under "Deferred" and is
built when a user needs it.

## Consequences

- Every screen that exists works on real data.
- Integrations (SDKs, MCP, webhooks, DATEV) wait for real demand. The OpenAPI document lets
  developers generate clients today.
