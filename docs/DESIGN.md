# Design system: Classic White

A calm, light dashboard: white surfaces on a light grey canvas, thin borders, one accent colour,
data first. The tokens live in one file, `web/src/styles/tokens.css`, and are mapped to Tailwind in
`web/src/styles/app.css`. `pnpm lint` runs `scripts/check-contrast.mjs`, which fails below 4.5:1
for text and 3:1 for control borders and chart marks.

## Identity

- Wordmark: "Belegwerk" in Inter 600. Mark: a document with a folded corner and a check
  (`web/public/mark.svg`), original work.
- Footer: "Belegwerk by Pixelcity", version, and the AGPL source link.

## Rules

| Do | Do not |
| --- | --- |
| Use the accent (`#2F5BEA`) only for interactive or active things | Use colour for decoration, gradients or glass effects |
| Give every status an icon and a text label (`StatusChip`) | Signal status by colour alone |
| Use tabular numerals for money, counts and dates; mono for IDs, hashes and rule IDs | Mix number widths in columns |
| Right-align numeric table columns | |
| Write short, calm copy: what happened, why, what to do next | Use exclamation marks, emoji or marketing language |
| Give every card a loading, an empty (with one next action) and an error state | Show blank panels |
| Give every chart a title, a screen-reader summary and "Als Tabelle anzeigen" | Rely on hover tooltips for information |
| Format with `Intl` (`web/src/format.ts`): `1.234,56 €`, `12.12.2026` | Format numbers by hand |

Type scale: 12, 13, 14 (base), 16 (section titles, 600), 20 (page titles, 600), 28 (KPI, 600).
Radii: 6 controls, 8 cards. A shadow is used only for raised layers (dialogs, toasts).

## Components

`web/src/components/ui.tsx`: Button, Input, Textarea, Select, Check, Field (label, hint and error
wired by id), Card, PageHeader, StatusChip, Alert, Skeleton/Loading, Empty, ErrorState, KeyValue,
Mono, Dialog (native `<dialog>`), Dropzone, Table, Toast. Charts: Recharts with a table toggle.

Dark mode tokens exist but are not enabled.
