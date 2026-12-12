import { useQuery } from "@tanstack/react-query";
import { Link, useNavigate } from "@tanstack/react-router";
import { ArrowDownRight, ArrowRight, ArrowUpRight, Minus, Plus } from "lucide-react";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { api } from "../api";
import { Button, Card, Empty, ErrorState, Loading, Mono, PageHeader, Select, Skeleton, StatusChip, Table, cx, td, th } from "../components/ui";
import { bytes, date, dateTime, money, num } from "../format";
import { useSession } from "../session";

interface Dash {
  days: number;
  kpis: { issued: number; issuedPrev: number; received: number; receivedPrev: number; failed: number; validated: number; failedPrev: number; validatedPrev: number; archived: number; archivedPrev: number };
  activity: { day: string; issued: number; received: number; archived: number }[];
  topRules: { ruleId: string | null; message: string; n: number }[];
  review: { id: string; status: string; fileName: string; number: string | null; sellerName: string | null; gross: string | null; currency: string | null; createdAt: string }[];
  reviewCount: number;
  drafts: { id: string; typeCode: string; buyerName: string | null; updatedAt: string }[];
  recent: { kind: "incoming" | "outgoing"; id: string; label: string; counterparty: string | null; status: string; verdict: string; gross: string | null; currency: string | null; at: string }[];
  system: {
    validator: string;
    mailboxes: { total: number; failing: number; lastPoll: string | null };
    integrity: { ok: boolean; checked: number; createdAt: string } | null;
    storage: { files: number; bytes: number };
  };
}

const series = [
  { key: "issued", color: "var(--chart-1)" },
  { key: "received", color: "var(--chart-2)" },
  { key: "archived", color: "var(--chart-3)" },
] as const;
// series differ by dash pattern as well as colour
const dashes = [undefined, "6 3", "2 3"];

export function Dashboard() {
  const { t } = useTranslation();
  const { base, can } = useSession();
  const [days, setDays] = useState(30);
  const q = useQuery({ queryKey: ["dashboard", base, days], queryFn: () => api.get<Dash>(`${base}/dashboard?days=${days}`) });
  const d = q.data;
  const rate = (f: number, v: number) => (v === 0 ? null : (f / v) * 100);

  return (
    <>
      <PageHeader title={t("dashboard.title")}
        actions={<>
          <Select aria-label={t("dashboard.range")} value={days} onChange={(e) => setDays(Number(e.target.value))} className="w-40">
            {[7, 30, 90].map((n) => <option key={n} value={n}>{t("dashboard.lastDays", { count: n })}</option>)}
          </Select>
          {can("invoices.write") && <Link to="/ausgang/neu"><Button variant="primary"><Plus aria-hidden size={15} />{t("outgoing.new")}</Button></Link>}
        </>} />
      {q.error && <ErrorState error={q.error} retry={q.refetch} />}

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <Kpi label={t("dashboard.issued")} value={d?.kpis.issued} prev={d?.kpis.issuedPrev} spark={d?.activity.map((a) => a.issued)} color="var(--chart-1)" />
        <Kpi label={t("dashboard.received")} value={d?.kpis.received} prev={d?.kpis.receivedPrev} spark={d?.activity.map((a) => a.received)} color="var(--chart-2)" />
        <Kpi label={t("dashboard.errorRate")} value={d ? rate(d.kpis.failed, d.kpis.validated) : undefined}
          prev={d ? rate(d.kpis.failedPrev, d.kpis.validatedPrev) : undefined} percent invert
          note={d ? t("dashboard.ofValidations", { count: d.kpis.validated }) : undefined} />
        <Kpi label={t("dashboard.archived")} value={d?.kpis.archived} prev={d?.kpis.archivedPrev} spark={d?.activity.map((a) => a.archived)} color="var(--chart-3)" total />
      </div>

      <div className="mt-4 grid grid-cols-1 gap-4 lg:grid-cols-3">
        <div className="lg:col-span-2"><ActivityCard data={d?.activity} /></div>
        <Card title={t("dashboard.topErrors")} bodyClass="p-0" actions={<Link to="/pruefen" className="text-sm text-accent hover:underline">{t("common.all")}</Link>}>
          {!d ? <div className="p-4"><Loading /></div> : d.topRules.length === 0 ? <Empty title={t("dashboard.noErrors")} text={t("dashboard.noErrorsText", { count: days })} /> : (
            <ul className="divide-y divide-line">
              {d.topRules.map((r) => (
                <li key={r.ruleId ?? r.message} className="flex items-start gap-3 px-4 py-2.5">
                  <div className="min-w-0 flex-1">
                    <Mono>{r.ruleId ?? "–"}</Mono>
                    <p className="line-clamp-2 text-sm text-fg-2" title={r.message}>{r.message}</p>
                  </div>
                  <span className="tabular text-base font-medium">{num(r.n)}</span>
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>

      <div className="mt-4 grid grid-cols-1 gap-4 lg:grid-cols-2">
        <Card title={t("dashboard.waitingReview")} bodyClass="p-0" actions={d && <span className="tabular text-sm text-fg-2">{num(d.reviewCount)}</span>}>
          {!d ? <div className="p-4"><Loading /></div> : d.review.length === 0 ? <Empty title={t("dashboard.queueEmpty")} text={t("dashboard.queueEmptyText")} action={can("inbox.write") ? <Link to="/eingang"><Button size="sm">{t("inbox.upload")}</Button></Link> : undefined} /> : (
            <ul className="divide-y divide-line">
              {d.review.map((r) => (
                <li key={r.id}><Link to="/eingang/$id" params={{ id: r.id }} className="flex items-center gap-3 px-4 py-2.5 hover:bg-subtle">
                  <div className="min-w-0 flex-1"><p className="truncate text-base">{r.sellerName ?? r.fileName}</p><p className="text-xs text-fg-3">{r.number ?? "–"} · {date(r.createdAt)}</p></div>
                  <span className="tabular text-base">{money(r.gross, r.currency ?? "EUR")}</span>
                  <StatusChip status={r.status} />
                </Link></li>
              ))}
            </ul>
          )}
        </Card>
        <Card title={t("dashboard.drafts")} bodyClass="p-0">
          {!d ? <div className="p-4"><Loading /></div> : d.drafts.length === 0 ? <Empty title={t("dashboard.noDrafts")} action={can("invoices.write") ? <Link to="/ausgang/neu"><Button size="sm">{t("outgoing.new")}</Button></Link> : undefined} /> : (
            <ul className="divide-y divide-line">
              {d.drafts.map((r) => (
                <li key={r.id}><Link to="/ausgang/$id" params={{ id: r.id }} className="flex items-center gap-3 px-4 py-2.5 hover:bg-subtle">
                  <div className="min-w-0 flex-1"><p className="truncate text-base">{r.buyerName ?? t("outgoing.noBuyer")}</p><p className="text-xs text-fg-3">{t(`typeCode.${r.typeCode}`)} · {t("common.updated")} {dateTime(r.updatedAt)}</p></div>
                  <ArrowRight aria-hidden size={15} className="text-fg-3" />
                </Link></li>
              ))}
            </ul>
          )}
        </Card>
      </div>

      <div className="mt-4"><RecentTable rows={d?.recent} /></div>
      <div className="mt-4"><SystemCard s={d?.system} /></div>
    </>
  );
}

function Kpi({ label, value, prev, spark, color, percent, invert, note, total }: {
  label: string; value: number | null | undefined; prev: number | null | undefined; spark?: number[]; color?: string; percent?: boolean; invert?: boolean; note?: string; total?: boolean;
}) {
  const { t } = useTranslation();
  const fmt = (v: number) => (percent ? `${num(v, 1)} %` : num(v));
  let delta: React.ReactNode = null;
  if (value != null && prev != null) {
    const diff = value - prev;
    const up = diff > 0, flat = diff === 0;
    const good = flat ? null : invert ? !up : up;
    const Icon = flat ? Minus : up ? ArrowUpRight : ArrowDownRight;
    delta = (
      <span className={cx("inline-flex flex-wrap items-center gap-x-1 text-xs", good === null ? "text-fg-2" : good ? "text-ok" : "text-bad")}>
        <Icon aria-hidden size={13} />
        {flat ? t("dashboard.unchanged") : `${up ? "+" : "−"}${percent ? `${num(Math.abs(diff), 1)} ${t("dashboard.points")}` : num(Math.abs(diff))}`}
        <span className="text-fg-3">{total ? t("dashboard.inPeriod") : t("dashboard.vsPrev")}</span>
      </span>
    );
  }
  return (
    <div className="rounded-card border border-line bg-surface p-4">
      <p className="text-sm text-fg-2">{label}</p>
      {value === undefined ? <Skeleton className="mt-2 h-8 w-24" /> : <p className="mt-1 text-kpi font-semibold tracking-tight tabular">{value === null ? "–" : fmt(value)}</p>}
      <div className="mt-1 flex min-h-5 items-end justify-between gap-2">
        <div className="min-w-0">{delta}{note && <p className="text-xs text-fg-3">{note}</p>}</div>
        {spark && spark.length > 1 && <Sparkline values={spark} color={color ?? "var(--accent)"} />}
      </div>
    </div>
  );
}

function Sparkline({ values, color }: { values: number[]; color: string }) {
  const max = Math.max(1, ...values), w = 72, h = 22;
  const pts = values.map((v, i) => `${(i / (values.length - 1)) * w},${h - (v / max) * (h - 2) - 1}`).join(" ");
  return <svg aria-hidden width={w} height={h} className="shrink-0"><polyline points={pts} fill="none" stroke={color} strokeWidth={1.5} strokeLinejoin="round" /></svg>;
}

function ActivityCard({ data }: { data: Dash["activity"] | undefined }) {
  const { t } = useTranslation();
  const [asTable, setAsTable] = useState(false);
  const totals = data && series.map((s) => [t(`dashboard.${s.key}`), data.reduce((a, r) => a + r[s.key], 0)] as const);
  return (
    <Card title={t("dashboard.activity")} actions={<Button size="sm" variant="ghost" onClick={() => setAsTable(!asTable)} aria-pressed={asTable}>{asTable ? t("chart.asChart") : t("chart.asTable")}</Button>}>
      {!data ? <Skeleton className="h-64 w-full" /> : (
        <>
          <p className="sr-only">{t("chart.summary", { items: totals?.map(([k, v]) => `${k}: ${v}`).join(", ") })}</p>
          {asTable ? (
            <div className="max-h-72 overflow-y-auto">
              <Table label={t("dashboard.activity")}>
                <thead><tr><th className={th}>{t("common.date")}</th>{series.map((s) => <th key={s.key} className={`${th} text-right`}>{t(`dashboard.${s.key}`)}</th>)}</tr></thead>
                <tbody>{data.map((r) => <tr key={r.day}><td className={td}>{date(r.day)}</td>{series.map((s) => <td key={s.key} className={`${td} text-right`}>{r[s.key]}</td>)}</tr>)}</tbody>
              </Table>
            </div>
          ) : (
            <>
            <ul aria-hidden className="mb-2 flex flex-wrap gap-x-5 gap-y-1 text-sm text-fg-2">
              {series.map((s, si) => (
                <li key={s.key} className="inline-flex items-center gap-1.5">
                  <svg width="18" height="6"><line x1="0" y1="3" x2="18" y2="3" stroke={s.color} strokeWidth="2" strokeDasharray={dashes[si]} /></svg>
                  {t(`dashboard.${s.key}`)}
                </li>
              ))}
            </ul>
            <div aria-hidden className="h-60">
              <ResponsiveContainer width="100%" height="100%">
                <LineChart accessibilityLayer={false} data={data} margin={{ top: 8, right: 8, bottom: 0, left: -16 }}>
                  <CartesianGrid stroke="var(--chart-grid)" vertical={false} />
                  <XAxis dataKey="day" tickFormatter={(v: string) => date(v).slice(0, 6)} tick={{ fontSize: 12, fill: "var(--text-tertiary)" }} tickLine={false} axisLine={{ stroke: "var(--border)" }} minTickGap={24} />
                  <YAxis allowDecimals={false} tick={{ fontSize: 12, fill: "var(--text-tertiary)" }} tickLine={false} axisLine={false} />
                  <Tooltip labelFormatter={(v) => date(String(v))} contentStyle={{ border: "1px solid var(--border)", borderRadius: 8, boxShadow: "var(--shadow-raised)", fontSize: 13 }} />
                  {series.map((s, si) => (
                    <Line key={s.key} dataKey={s.key} name={t(`dashboard.${s.key}`)} stroke={s.color} strokeWidth={2} dot={false} isAnimationActive={false} strokeDasharray={dashes[si]} />
                  ))}
                </LineChart>
              </ResponsiveContainer>
            </div>
            </>
          )}
        </>
      )}
    </Card>
  );
}

function RecentTable({ rows }: { rows: Dash["recent"] | undefined }) {
  const { t } = useTranslation();
  const nav = useNavigate();
  return (
    <Card title={t("dashboard.recent")} bodyClass="p-0">
      {!rows ? <div className="p-4"><Loading /></div> : rows.length === 0 ? <Empty title={t("dashboard.noRecent")} text={t("dashboard.noRecentText")} /> : (
        <Table label={t("dashboard.recent")}>
          <thead><tr>
            <th className={th}>{t("common.document")}</th><th className={th}>{t("common.direction")}</th><th className={th}>{t("common.counterparty")}</th>
            <th className={th}>{t("common.status")}</th><th className={`${th} text-right`}>{t("common.amount")}</th><th className={th}>{t("common.time")}</th>
          </tr></thead>
          <tbody>
            {rows.map((r) => {
              const open = () => r.kind === "incoming" ? nav({ to: "/eingang/$id", params: { id: r.id } }) : nav({ to: "/ausgang/$id", params: { id: r.id } });
              return (
                <tr key={r.kind + r.id} className="cursor-pointer hover:bg-subtle" onClick={open}>
                  <td className={td}>
                    {r.kind === "incoming"
                      ? <Link to="/eingang/$id" params={{ id: r.id }} className="hover:underline" onClick={(e) => e.stopPropagation()}>{r.label}</Link>
                      : <Link to="/ausgang/$id" params={{ id: r.id }} className="hover:underline" onClick={(e) => e.stopPropagation()}>{r.label}</Link>}
                  </td>
                  <td className={`${td} text-fg-2`}>{t(`direction.${r.kind}`)}</td>
                  <td className={`${td} max-w-56 truncate text-fg-2`}>{r.counterparty ?? "–"}</td>
                  <td className={td}><StatusChip status={r.status} /></td>
                  <td className={`${td} text-right`}>{money(r.gross, r.currency ?? "EUR")}</td>
                  <td className={`${td} whitespace-nowrap text-fg-2`}>{dateTime(r.at)}</td>
                </tr>
              );
            })}
          </tbody>
        </Table>
      )}
    </Card>
  );
}

function SystemCard({ s }: { s: Dash["system"] | undefined }) {
  const { t } = useTranslation();
  if (!s) return <Card title={t("dashboard.system")}><Loading rows={2} /></Card>;
  const items: [string, string, string, string?][] = [
    [t("dashboard.validator"), "ok", t("status.ok"), s.validator],
    [t("dashboard.mail"), s.mailboxes.total === 0 ? "unknown" : s.mailboxes.failing > 0 ? "failed" : "ok",
      s.mailboxes.total === 0 ? t("dashboard.noMailbox") : s.mailboxes.failing > 0 ? t("dashboard.mailFailing", { count: s.mailboxes.failing }) : t("status.ok"),
      s.mailboxes.lastPoll ? `${t("dashboard.lastPoll")} ${dateTime(s.mailboxes.lastPoll)}` : undefined],
    [t("dashboard.integrity"), !s.integrity ? "unknown" : s.integrity.ok ? "ok" : "failed",
      !s.integrity ? t("dashboard.notChecked") : s.integrity.ok ? t("status.ok") : t("status.failed"),
      s.integrity ? `${dateTime(s.integrity.createdAt)} · ${t("dashboard.filesChecked", { count: s.integrity.checked })}` : undefined],
    [t("dashboard.storage"), "ok", bytes(s.storage.bytes), t("dashboard.files", { count: s.storage.files })],
  ];
  return (
    <Card title={t("dashboard.system")}>
      <ul className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {items.map(([label, status, text, sub]) => (
          <li key={label} className="flex flex-col gap-1.5">
            <span className="text-sm text-fg-2">{label}</span>
            <span><StatusChip status={status} label={text} /></span>
            {sub && <span className="text-xs text-fg-3 break-words">{sub}</span>}
          </li>
        ))}
      </ul>
    </Card>
  );
}
