import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useNavigate, useParams } from "@tanstack/react-router";
import { Check, Download, X } from "lucide-react";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import { api, type Incoming, type Org } from "../api";
import {
  Alert, Button, Card, Dialog, Dropzone, Empty, ErrorState, Field, Input, KeyValue, Loading, Mono, PageHeader, StatusChip, Table, Textarea, cx, errorText, td, th, useToast,
} from "../components/ui";
import { date, dateTime, money } from "../format";
import { useSession } from "../session";
import { ReadableView } from "./Outgoing";
import { ReportView } from "./Validate";

const filters = ["", "valid", "invalid", "in_review", "approved", "rejected"] as const;
type Ingested = { fileName: string; outcome: "created" | "duplicate" | "skipped"; id: string | null; verdict: string | null; duplicateOf: string | null };

export function InboxList() {
  const { t } = useTranslation();
  const { base, can } = useSession();
  const nav = useNavigate();
  const qc = useQueryClient();
  const [status, setStatus] = useState<(typeof filters)[number]>("");
  const [q, setQ] = useState("");
  const [result, setResult] = useState<Ingested[] | null>(null);
  const params = new URLSearchParams();
  if (status) params.set("status", status);
  if (q) params.set("q", q);
  const list = useQuery({ queryKey: ["inbox", base, status, q], queryFn: () => api.get<Incoming[]>(`${base}/inbox?${params}`) });
  const upload = useMutation({
    mutationFn: (files: File[]) => api.upload<Ingested[]>(`${base}/inbox`, files),
    onSuccess: (r) => { setResult(r); qc.invalidateQueries({ queryKey: ["inbox"] }); qc.invalidateQueries({ queryKey: ["dashboard"] }); },
  });
  const counts = result && {
    created: result.filter((r) => r.outcome === "created").length,
    duplicate: result.filter((r) => r.outcome === "duplicate").length,
    skipped: result.filter((r) => r.outcome === "skipped").length,
  };
  return (
    <>
      <PageHeader title={t("inbox.title")} description={t("inbox.description")} />
      <div className="flex flex-col gap-4">
        {can("inbox.write") && <Dropzone onFiles={(f) => upload.mutate(f)} disabled={upload.isPending} />}
        <div aria-live="polite">
          {upload.isPending && <Alert>{t("inbox.processing")}</Alert>}
          {upload.error && <Alert tone="bad">{errorText(t, upload.error)}</Alert>}
          {counts && <Alert tone={counts.created ? "ok" : "neutral"}>{t("inbox.uploadResult", counts)}</Alert>}
        </div>
        <Card bodyClass="p-0">
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-line px-4 py-3">
            <div role="tablist" aria-label={t("common.filter")} className="flex flex-wrap gap-1">
              {filters.map((f) => (
                <button key={f || "all"} role="tab" aria-selected={status === f} onClick={() => setStatus(f)}
                  className={cx("h-7 rounded-ctl px-2.5 text-sm", status === f ? "bg-accent-subtle font-medium text-accent" : "text-fg-2 hover:bg-subtle")}>
                  {f ? t(`status.${f}`) : t("common.all")}
                </button>
              ))}
            </div>
            <Input aria-label={t("common.search")} placeholder={t("inbox.search")} value={q} onChange={(e) => setQ(e.target.value)} className="w-full sm:w-64" />
          </div>
          {list.isPending ? <div className="p-4"><Loading rows={5} /></div> : list.error ? <div className="p-4"><ErrorState error={list.error} retry={list.refetch} /></div>
            : list.data.length === 0 ? <Empty title={t("inbox.empty")} text={t("inbox.emptyText")} action={<Link to="/einstellungen/$tab" params={{ tab: "postfaecher" }}><Button size="sm">{t("inbox.setupMailbox")}</Button></Link>} /> : (
              <Table label={t("inbox.title")}>
                <thead><tr>
                  <th className={th}>{t("inbox.supplier")}</th><th className={th}>{t("outgoing.number")}</th><th className={th}>{t("outgoing.issueDate")}</th>
                  <th className={`${th} text-right`}>{t("outgoing.gross")}</th><th className={th}>{t("inbox.source")}</th><th className={th}>{t("common.status")}</th><th className={th}>{t("inbox.receivedAt")}</th>
                </tr></thead>
                <tbody>
                  {list.data.map((r) => (
                    <tr key={r.id} className="cursor-pointer hover:bg-subtle" onClick={() => nav({ to: "/eingang/$id", params: { id: r.id } })}>
                      <td className={`${td} max-w-64`}>
                        <Link to="/eingang/$id" params={{ id: r.id }} onClick={(e) => e.stopPropagation()} className="block truncate font-medium hover:underline">{r.sellerName ?? r.fileName}</Link>
                        {r.duplicateOf && <span className="text-xs text-warn">{t("inbox.possibleDuplicate")}</span>}
                      </td>
                      <td className={td}>{r.number ?? "–"}</td>
                      <td className={`${td} text-fg-2`}>{date(r.issueDate)}</td>
                      <td className={`${td} text-right`}>{money(r.gross, r.currency ?? "EUR")}</td>
                      <td className={`${td} text-fg-2`}>{r.mailbox ?? t(`source.${r.source}`)}</td>
                      <td className={td}><StatusChip status={r.verdict === "not_einvoice" && r.status === "invalid" ? "not_einvoice" : r.status} /></td>
                      <td className={`${td} whitespace-nowrap text-fg-2`}>{dateTime(r.createdAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </Table>
            )}
        </Card>
      </div>
    </>
  );
}

export function InboxDetail() {
  const { t, i18n } = useTranslation();
  const { id } = useParams({ strict: false }) as { id: string };
  const { base, can, me } = useSession();
  const qc = useQueryClient();
  const toast = useToast();
  const [rejecting, setRejecting] = useState(false);
  const [reason, setReason] = useState("");
  const item = useQuery({ queryKey: ["inbox-item", base, id], queryFn: () => api.get<Incoming & { firstApprovedBy?: string | null }>(`${base}/inbox/${id}`) });
  const org = useQuery({ queryKey: ["org", base], queryFn: () => api.get<Org>(base) });
  const decide = useMutation({
    mutationFn: (a: "approve" | "reject") => api.post<Incoming>(`${base}/inbox/${id}/${a}`, a === "reject" ? { reason } : undefined),
    onSuccess: (r) => {
      setRejecting(false);
      toast("ok", t(`inbox.done.${r.status}`));
      qc.invalidateQueries({ queryKey: ["inbox-item", base, id] });
      qc.invalidateQueries({ queryKey: ["inbox"] });
      qc.invalidateQueries({ queryKey: ["dashboard"] });
    },
  });
  if (item.isPending) return <Loading rows={6} />;
  if (item.error) return <ErrorState error={item.error} retry={item.refetch} />;
  const r = item.data;
  const open = ["valid", "in_review"].includes(r.status);
  const secondNeeded = r.status === "in_review";
  const sameApprover = secondNeeded && r.firstApprovedBy === me.id;
  return (
    <>
      <PageHeader title={r.sellerName ?? r.fileName}
        description={<span className="inline-flex flex-wrap items-center gap-2"><StatusChip status={r.verdict === "not_einvoice" && r.status === "invalid" ? "not_einvoice" : r.status} />{r.number && <span>{r.number}</span>}</span>}
        actions={can("inbox.decide") && <>
          {(open || r.status === "invalid") && <Button variant="danger" onClick={() => setRejecting(true)}><X aria-hidden size={15} />{t("inbox.reject")}</Button>}
          {open && <Button variant="primary" disabled={sameApprover || decide.isPending} title={sameApprover ? t("inbox.secondPersonNeeded") : undefined} onClick={() => decide.mutate("approve")}>
            <Check aria-hidden size={15} />{secondNeeded ? t("inbox.secondApproval") : t("inbox.approve")}</Button>}
        </>} />
      <div className="flex flex-col gap-4">
        {decide.error && <Alert tone="bad">{errorText(t, decide.error)}</Alert>}
        {r.duplicateOf && <Alert tone="warn" title={t("inbox.duplicateTitle")}><Link to="/eingang/$id" params={{ id: r.duplicateOf }} className="text-accent underline">{t("inbox.duplicateLink")}</Link></Alert>}
        {secondNeeded && <Alert tone="warn" title={t("inbox.fourEyesTitle")}>{sameApprover ? t("inbox.secondPersonNeeded") : t("inbox.fourEyesText", { name: r.firstApprovedByName ?? "–" })}</Alert>}
        {r.status === "invalid" && <Alert tone="bad" title={t("inbox.invalidTitle")}>{t("inbox.invalidText")}</Alert>}
        {r.status === "rejected" && <Alert title={t("inbox.rejectedBy", { name: r.decidedByName ?? "–", date: dateTime(r.decidedAt) })}>{r.rejectReason}</Alert>}
        {r.status === "approved" && <Alert tone="ok">{t("inbox.approvedBy", { name: r.decidedByName ?? "–", date: dateTime(r.decidedAt) })}</Alert>}

        <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
          <Card title={t("outgoing.details")} className="lg:col-span-2">
            <KeyValue items={[
              [t("inbox.supplier"), r.sellerName ?? "–"],
              [t("inbox.supplierVat"), r.sellerVatId ?? "–"],
              [t("outgoing.number"), r.number ?? "–"],
              [t("outgoing.issueDate"), date(r.issueDate)],
              [t("outgoing.gross"), money(r.gross, r.currency ?? "EUR")],
              [t("inbox.source"), r.mailbox ?? t(`source.${r.source}`)],
              [t("inbox.file"), <Mono key="f">{r.fileName}</Mono>],
              [t("inbox.receivedAt"), dateTime(r.createdAt)],
            ]} />
          </Card>
          <Card title={t("outgoing.files")}>
            <div className="flex flex-col items-start gap-2">
              <a href={`${base}/documents/${r.documentId}/download`}><Button><Download aria-hidden size={15} />{t("inbox.downloadOriginal")}</Button></a>
              {r.verdict !== "not_einvoice" && r.verdict !== "unsupported" &&
                <a href={`${base}/documents/${r.documentId}/readable.pdf?lang=${i18n.language}`}><Button variant="ghost"><Download aria-hidden size={15} />{t("outgoing.downloadReadable")}</Button></a>}
              {org.data?.fourEyes && <p className="text-xs text-fg-3">{t("inbox.fourEyesOn")}</p>}
            </div>
          </Card>
        </div>
        {r.report && <Card title={t("validate.reportTitle")}><ReportView report={r.report} /></Card>}
        {r.verdict !== "not_einvoice" && r.verdict !== "unsupported" && r.report?.syntax && <ReadableView url={`${base}/documents/${r.documentId}/view?lang=${i18n.language}`} />}
      </div>
      <Dialog open={rejecting} onClose={() => setRejecting(false)} title={t("inbox.rejectTitle")}
        footer={<><Button onClick={() => setRejecting(false)}>{t("common.cancel")}</Button><Button variant="danger" disabled={!reason.trim() || decide.isPending} onClick={() => decide.mutate("reject")}>{t("inbox.reject")}</Button></>}>
        <Field label={t("inbox.reason")} hint={t("inbox.reasonHint")}>{(p) => <Textarea {...p} value={reason} onChange={(e) => setReason(e.target.value)} />}</Field>
      </Dialog>
    </>
  );
}
