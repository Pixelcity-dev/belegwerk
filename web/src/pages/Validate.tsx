import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import { api, type Issue, type Report, type StoredReport } from "../api";
import { Alert, Button, Card, Dropzone, Empty, ErrorState, Input, KeyValue, Loading, Mono, PageHeader, StatusChip, Table, errorText, td, th } from "../components/ui";
import { dateTime, money } from "../format";
import { useSession } from "../session";
import { PublicLayout } from "./Auth";

const order = { error: 0, warning: 1, info: 2 } as const;

/** Verdict, format, engine and the issues with official rule IDs. Accepts a live or a stored report. */
export function ReportView({ report }: { report: Report | StoredReport }) {
  const { t } = useTranslation();
  const issues = [...report.issues].sort((a, b) => order[a.severity] - order[b.severity]);
  const errors = issues.filter((i) => i.severity === "error").length;
  const warnings = issues.filter((i) => i.severity === "warning").length;
  const summary = "summary" in report ? report.summary : null;
  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center gap-3">
        <StatusChip status={report.verdict} label={t(`verdict.${report.verdict}`)} />
        <span className="text-base font-medium">{report.fileName}</span>
        <span className="text-sm text-fg-2 tabular">{t("report.counts", { errors, warnings })}</span>
      </div>
      {report.verdict === "not_einvoice" && <Alert tone="warn" title={t("report.notEinvoiceTitle")}>{t("report.notEinvoiceText")}</Alert>}
      <KeyValue items={[
        [t("report.format"), [report.syntax, report.profile].filter(Boolean).join(" · ") || "–"],
        [t("report.container"), report.container ? t(`report.containers.${report.container}`) : "–"],
        ...(summary ? [
          [t("report.number"), summary.number ?? "–"],
          [t("report.seller"), summary.sellerName ?? "–"],
          [t("report.gross"), summary.grossAmount != null ? money(summary.grossAmount, summary.currency ?? "EUR") : "–"],
        ] as [string, string][] : []),
        [t("report.engine"), report.engine ?? "–"],
        [t("report.sha"), <Mono key="s" className="break-all">{report.sha256}</Mono>],
      ]} />
      {issues.length === 0 ? <p className="text-base text-fg-2">{t("report.noIssues")}</p> : <IssueTable issues={issues} />}
    </div>
  );
}

function IssueTable({ issues }: { issues: Issue[] }) {
  const { t } = useTranslation();
  return (
    <Table label={t("report.issues")}>
      <thead><tr>
        <th className={th}>{t("report.severity")}</th><th className={th}>{t("report.rule")}</th>
        <th className={th}>{t("report.message")}</th><th className={th}>{t("report.location")}</th>
      </tr></thead>
      <tbody>
        {issues.map((i, n) => (
          <tr key={n}>
            <td className={td}><StatusChip status={i.severity} label={t(`severity.${i.severity}`)} /></td>
            <td className={`${td} whitespace-nowrap`}><Mono>{i.ruleId ?? "–"}</Mono>{i.part === "pdfa" && <span className="ml-1.5 text-xs text-fg-3">PDF/A</span>}</td>
            <td className={`${td} min-w-64`}>{i.message}</td>
            <td className={`${td} max-w-64`}>
              {i.line != null ? <span className="tabular">{t("report.line", { line: i.line })}</span>
                : i.location ? <Mono className="block truncate text-fg-2" >{shortPath(i.location)}</Mono> : "–"}
            </td>
          </tr>
        ))}
      </tbody>
    </Table>
  );
}

/** "/Q{ns}CrossIndustryInvoice[1]/Q{ns}Foo[1]" -> "/CrossIndustryInvoice/Foo" */
const shortPath = (p: string) => p.replace(/Q\{[^}]*\}/g, "").replace(/\[1\]/g, "");

export function ValidatePage() {
  const { t } = useTranslation();
  const { base } = useSession();
  const qc = useQueryClient();
  const [results, setResults] = useState<{ id?: string; report?: Report; fileName?: string; skipped?: boolean }[]>([]);
  const [selected, setSelected] = useState<string | null>(null);
  const [q, setQ] = useState("");
  const run = useMutation({
    mutationFn: (files: File[]) => api.upload<{ id?: string; report?: Report; fileName?: string; skipped?: boolean }[]>(`${base}/validate`, files),
    onSuccess: (r) => { setResults(r); qc.invalidateQueries({ queryKey: ["reports"] }); },
  });
  const history = useQuery({ queryKey: ["reports", base, q], queryFn: () => api.get<StoredReport[]>(`${base}/reports${q ? `?q=${encodeURIComponent(q)}` : ""}`) });
  const detail = useQuery({ queryKey: ["report", selected], enabled: !!selected, queryFn: () => api.get<StoredReport>(`${base}/reports/${selected}`) });

  return (
    <>
      <PageHeader title={t("validate.title")} description={t("validate.description")} />
      <div className="flex flex-col gap-4">
        <Dropzone onFiles={(f) => run.mutate(f)} disabled={run.isPending} />
        {run.isPending && <Card><div role="status" aria-live="polite" className="text-base text-fg-2">{t("validate.running")}</div></Card>}
        {run.error && <Alert tone="bad">{errorText(t, run.error)}</Alert>}
        {results.map((r, i) => (
          <Card key={r.id ?? i}>
            {r.report ? <ReportView report={r.report} /> : <p className="text-base text-fg-2">{t("validate.skipped", { name: r.fileName })}</p>}
          </Card>
        ))}
        <Card title={t("validate.history")} bodyClass="p-0"
          actions={<Input aria-label={t("common.search")} placeholder={t("common.search")} value={q} onChange={(e) => setQ(e.target.value)} className="w-48" />}>
          {history.isPending ? <div className="p-4"><Loading /></div> : history.error ? <div className="p-4"><ErrorState error={history.error} retry={history.refetch} /></div>
            : history.data.length === 0 ? <Empty title={t("validate.noHistory")} text={t("validate.noHistoryText")} /> : (
              <Table label={t("validate.history")}>
                <thead><tr>
                  <th className={th}>{t("report.file")}</th><th className={th}>{t("report.result")}</th><th className={th}>{t("report.format")}</th>
                  <th className={`${th} text-right`}>{t("report.errorsCol")}</th><th className={th}>{t("common.date")}</th><th className={th}><span className="sr-only">{t("common.actions")}</span></th>
                </tr></thead>
                <tbody>
                  {history.data.map((r) => (
                    <tr key={r.id} className={selected === r.id ? "bg-accent-subtle" : "hover:bg-subtle"}>
                      <td className={`${td} max-w-72 truncate`}>{r.fileName}</td>
                      <td className={td}><StatusChip status={r.verdict} label={t(`verdict.${r.verdict}`)} /></td>
                      <td className={`${td} text-fg-2`}>{[r.syntax, r.profile].filter(Boolean).join(" · ") || "–"}</td>
                      <td className={`${td} text-right tabular`}>{r.errors}</td>
                      <td className={`${td} text-fg-2 whitespace-nowrap`}>{dateTime(r.createdAt)}</td>
                      <td className={`${td} text-right`}><Button size="sm" variant="ghost" onClick={() => setSelected(selected === r.id ? null : r.id)} aria-expanded={selected === r.id}>{t("common.details")}</Button></td>
                    </tr>
                  ))}
                </tbody>
              </Table>
            )}
        </Card>
        {selected && <Card title={t("validate.reportTitle")}>{detail.data ? <ReportView report={detail.data} /> : detail.error ? <ErrorState error={detail.error} /> : <Loading />}</Card>}
      </div>
    </>
  );
}

export function PublicValidate() {
  const { t } = useTranslation();
  const run = useMutation({ mutationFn: (files: File[]) => api.upload<Report>("/api/v1/public/validate", files.slice(0, 1)) });
  return (
    <PublicLayout wide>
      <h1 className="text-lg font-semibold tracking-tight">{t("validate.publicTitle")}</h1>
      <p className="mt-1 mb-6 text-base text-fg-2">{t("validate.publicDescription")}</p>
      <div className="flex flex-col gap-4">
        <Alert title={t("validate.privacyTitle")}>{t("validate.privacyText")}</Alert>
        <Dropzone onFiles={(f) => run.mutate(f)} multiple={false} accept=".xml,.pdf" disabled={run.isPending} />
        {run.isPending && <Card><div role="status" aria-live="polite" className="text-base text-fg-2">{t("validate.running")}</div></Card>}
        {run.error && <Alert tone="bad">{errorText(t, run.error)}</Alert>}
        {run.data && <Card><ReportView report={run.data} /></Card>}
      </div>
    </PublicLayout>
  );
}
