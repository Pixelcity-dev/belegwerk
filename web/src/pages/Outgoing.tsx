import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useNavigate, useParams } from "@tanstack/react-router";
import type { TFunction } from "i18next";
import { Copy, Download, FileMinus, Mail, Pencil, Plus, Trash2 } from "lucide-react";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import { ApiError, api, type Outgoing, type StoredReport } from "../api";
import {
  Alert, Button, Card, Dialog, Empty, ErrorState, Input, KeyValue, Loading, PageHeader, StatusChip, Table, cx, errorText, td, th, useToast,
} from "../components/ui";
import { date, dateTime, money } from "../format";
import { useSession } from "../session";
import { missingFieldsLabel, type Preview } from "./Editor";
import { ReportView } from "./Validate";

const filters = ["", "draft", "finalised", "sent", "paid", "cancelled"] as const;

/** Verdict chip plus the error/warning count, as used wherever a Report shows up in brief. */
function VerdictBadge({ report, t }: { report: NonNullable<Preview["report"]>; t: TFunction }) {
  return (
    <div className="flex items-center gap-2">
      <StatusChip status={report.verdict} label={t(`verdict.${report.verdict}`)} />
      <span className="text-sm text-fg-2 tabular">{t("report.counts", {
        errors: report.issues.filter((x) => x.severity === "error").length,
        warnings: report.issues.filter((x) => x.severity === "warning").length,
      })}</span>
    </div>
  );
}

export function OutgoingList() {
  const { t } = useTranslation();
  const { base, can } = useSession();
  const nav = useNavigate();
  const [status, setStatus] = useState<(typeof filters)[number]>("");
  const [q, setQ] = useState("");
  const params = new URLSearchParams();
  if (status) params.set("status", status);
  if (q) params.set("q", q);
  const list = useQuery({ queryKey: ["invoices", base, status, q], queryFn: () => api.get<Outgoing[]>(`${base}/invoices?${params}`) });
  return (
    <>
      <PageHeader title={t("outgoing.title")} description={t("outgoing.description")}
        actions={can("invoices.write") && <Link to="/ausgang/neu"><Button variant="primary"><Plus aria-hidden size={15} />{t("outgoing.new")}</Button></Link>} />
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
          <Input aria-label={t("common.search")} placeholder={t("outgoing.search")} value={q} onChange={(e) => setQ(e.target.value)} className="w-full sm:w-64" />
        </div>
        {list.isPending ? <div className="p-4"><Loading rows={5} /></div> : list.error ? <div className="p-4"><ErrorState error={list.error} retry={list.refetch} /></div>
          : list.data.length === 0 ? <Empty title={t("outgoing.empty")} text={t("outgoing.emptyText")} action={can("invoices.write") ? <Link to="/ausgang/neu"><Button>{t("outgoing.new")}</Button></Link> : undefined} /> : (
            <Table label={t("outgoing.title")}>
              <thead><tr>
                <th className={th}>{t("outgoing.number")}</th><th className={th}>{t("outgoing.type")}</th><th className={th}>{t("outgoing.buyer")}</th>
                <th className={th}>{t("outgoing.issueDate")}</th><th className={`${th} text-right`}>{t("outgoing.gross")}</th><th className={th}>{t("common.status")}</th>
              </tr></thead>
              <tbody>
                {list.data.map((r) => (
                  <tr key={r.id} className="cursor-pointer hover:bg-subtle" onClick={() => nav({ to: "/ausgang/$id", params: { id: r.id } })}>
                    <td className={`${td} font-medium`}><Link to="/ausgang/$id" params={{ id: r.id }} onClick={(e) => e.stopPropagation()} className="hover:underline">{r.number ?? t("status.draft")}</Link></td>
                    <td className={`${td} text-fg-2`}>{t(`typeCode.${r.typeCode}`)}</td>
                    <td className={`${td} max-w-64 truncate`}>{r.buyerName ?? "–"}</td>
                    <td className={`${td} text-fg-2`}>{date(r.issueDate)}</td>
                    <td className={`${td} text-right`}>{money(r.gross, r.currency)}</td>
                    <td className={td}><StatusChip status={r.status} /></td>
                  </tr>
                ))}
              </tbody>
            </Table>
          )}
      </Card>
    </>
  );
}

export function OutgoingDetail() {
  const { t, i18n } = useTranslation();
  const { id } = useParams({ strict: false }) as { id: string };
  const { base, can } = useSession();
  const qc = useQueryClient();
  const nav = useNavigate();
  const toast = useToast();
  const [confirm, setConfirm] = useState<"finalise" | "delete" | "send-email" | null>(null);
  const [failed, setFailed] = useState<StoredReport | null>(null);
  const inv = useQuery({ queryKey: ["invoice", base, id], queryFn: () => api.get<Outgoing>(`${base}/invoices/${id}`) });
  const isDraft = inv.data?.status === "draft";
  // Same official pre-check the editor shows, so a draft reviewed here gets the same up-to-date verdict
  // before you lock it in. It re-runs whenever the draft itself changes (updatedAt).
  const preview = useQuery({
    queryKey: ["invoice-preview", base, id, inv.data?.updatedAt],
    enabled: isDraft,
    queryFn: () => api.post<Preview>(`${base}/invoices/preview`, { ...inv.data!.data, seller: null, payment: null }),
  });
  const refresh = () => { qc.invalidateQueries({ queryKey: ["invoice", base, id] }); qc.invalidateQueries({ queryKey: ["invoices"] }); qc.invalidateQueries({ queryKey: ["dashboard"] }); };
  const act = useMutation({
    mutationFn: (a: { path: string; body?: unknown; method?: "post" | "del" }) => a.method === "del" ? api.del(`${base}/invoices/${id}`) : api.post<Outgoing>(`${base}/invoices/${id}/${a.path}`, a.body),
    onSuccess: (r, a) => {
      setConfirm(null);
      if (a.method === "del") { qc.invalidateQueries({ queryKey: ["invoices"] }); nav({ to: "/ausgang" }); return; }
      if (a.path === "duplicate" || a.path === "credit-note") { nav({ to: "/ausgang/$id/bearbeiten", params: { id: (r as Outgoing).id } }); return; }
      toast("ok", t(`outgoing.done.${a.path === "status" ? (a.body as { status: string }).status : a.path}`));
      setFailed(null);
      refresh();
    },
    onError: (e) => {
      setConfirm(null);
      if (e instanceof ApiError && e.code === "validation_failed") setFailed(e.body.report as StoredReport);
    },
  });
  // whether the instance has an outgoing mail server at all, so the button can say why it is disabled
  // instead of letting everyone find out by clicking it
  const smtpStatus = useQuery({ queryKey: ["smtp-status", base], queryFn: () => api.get<{ enabled: boolean }>(`${base}/smtp-status`) });
  const sendEmail = useMutation({
    mutationFn: () => api.post<Outgoing>(`${base}/invoices/${id}/send-email`),
    onSuccess: () => { setConfirm(null); toast("ok", t("outgoing.emailSent", { email: inv.data?.data.buyer?.email })); refresh(); },
    onError: () => setConfirm(null),
  });

  if (inv.isPending) return <Loading rows={6} />;
  if (inv.error) return <ErrorState error={inv.error} retry={inv.refetch} />;
  const r = inv.data;
  const d = r.data;
  const write = can("invoices.write");
  const file = (doc: string, suffix = "download") => `${base}/documents/${doc}/${suffix}`;

  return (
    <>
      <PageHeader
        title={r.number ? `${t(`typeCode.${r.typeCode}`)} ${r.number}` : t("outgoing.draftTitle", { type: t(`typeCode.${r.typeCode}`) })}
        description={<span className="inline-flex flex-wrap items-center gap-2"><StatusChip status={r.status} />{d.buyer?.name}</span>}
        actions={write && <>
          {r.status === "draft" && <>
            <Button variant="danger" onClick={() => setConfirm("delete")}><Trash2 aria-hidden size={15} />{t("common.delete")}</Button>
            <Link to="/ausgang/$id/bearbeiten" params={{ id }}><Button><Pencil aria-hidden size={15} />{t("common.edit")}</Button></Link>
            <Button variant="primary" disabled={!!preview.data && preview.data.missing.length > 0} onClick={() => setConfirm("finalise")}>{t("outgoing.finalise")}</Button>
          </>}
          {r.status === "finalised" && <Button onClick={() => act.mutate({ path: "status", body: { status: "sent" } })}>{t("outgoing.markSent")}</Button>}
          {(r.status === "finalised" || r.status === "sent") && <Button onClick={() => act.mutate({ path: "status", body: { status: "paid" } })}>{t("outgoing.markPaid")}</Button>}
          {["finalised", "sent", "paid"].includes(r.status) && (
            <Button onClick={() => setConfirm("send-email")} disabled={!d.buyer?.email || smtpStatus.data?.enabled === false}
              title={!d.buyer?.email ? t("outgoing.noBuyerEmailHint") : smtpStatus.data?.enabled === false ? t("outgoing.smtpNotSetHint") : undefined}>
              <Mail aria-hidden size={15} />{t("outgoing.sendEmail")}
            </Button>
          )}
          {["finalised", "sent", "paid"].includes(r.status) && r.typeCode === "380" && <Button onClick={() => act.mutate({ path: "credit-note" })}><FileMinus aria-hidden size={15} />{t("outgoing.creditNote")}</Button>}
          {r.status !== "draft" && <Button onClick={() => act.mutate({ path: "duplicate" })}><Copy aria-hidden size={15} />{t("outgoing.duplicate")}</Button>}
        </>} />

      <div className="flex flex-col gap-4">
        {(act.error || sendEmail.error) && !failed && <Alert tone="bad">{errorText(t, act.error ?? sendEmail.error)}</Alert>}
        {failed && <Card title={t("outgoing.blockedTitle")}><Alert tone="bad">{t("outgoing.blockedText")}</Alert><div className="mt-4"><ReportView report={failed} /></div></Card>}
        {isDraft && preview.data && preview.data.missing.length > 0 && (
          <Alert tone="warn" title={t("editor.incomplete")}>{missingFieldsLabel(t, preview.data.missing)}</Alert>
        )}

        <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
          <Card title={t("outgoing.details")} className="lg:col-span-2">
            <KeyValue items={[
              [t("outgoing.buyer"), [d.buyer?.name, d.buyer?.street, [d.buyer?.zip, d.buyer?.city].filter(Boolean).join(" "), d.buyer?.country].filter(Boolean).join(", ")],
              [t("editor.buyerVat"), d.buyer?.vatId ?? "–"],
              [t("outgoing.issueDate"), date(d.issueDate)],
              [t("editor.dueDate"), date(d.dueDate)],
              [t("editor.deliveryDate"), date(d.deliveryDate)],
              [t("editor.buyerReference"), d.buyerReference ?? "–"],
              [t("editor.orderReference"), d.orderReference ?? "–"],
              ...(d.precedingInvoice ? [[t("editor.precedingInvoice"), r.relatedInvoiceId
                ? <Link key="p" to="/ausgang/$id" params={{ id: r.relatedInvoiceId }} className="text-accent hover:underline">{d.precedingInvoice}</Link> : d.precedingInvoice]] as [string, React.ReactNode][] : []),
              [t("editor.paymentTerms"), d.paymentTerms ?? "–"],
              ...(r.finalisedAt ? [[t("outgoing.finalisedAt"), dateTime(r.finalisedAt)]] as [string, string][] : []),
            ]} />
          </Card>
          <Card title={t("editor.totals")}>
            {r.gross ? (
              <KeyValue items={[[t("editor.net"), money(r.net, r.currency)], [t("editor.vat"), money(r.vat, r.currency)], [t("editor.gross"), <strong key="g" className="tabular">{money(r.gross, r.currency)}</strong>]]} />
            ) : isDraft ? (
              preview.isPending ? <Loading rows={2} /> : preview.data?.totals ? (
                <>
                  <KeyValue items={[
                    [t("editor.net"), money(preview.data.totals.net, r.currency)],
                    [t("editor.vat"), money(preview.data.totals.vat, r.currency)],
                    [t("editor.gross"), <strong key="g" className="tabular">{money(preview.data.totals.gross, r.currency)}</strong>],
                  ]} />
                  <p className="mt-3 text-xs text-fg-3">{t("editor.roundingNote")}</p>
                </>
              ) : <p className="text-base text-fg-2">{t("editor.totalsPending")}</p>
            ) : <p className="text-base text-fg-2">{t("outgoing.totalsAfterFinalise")}</p>}
          </Card>
        </div>

        {isDraft && preview.data?.missing.length === 0 && preview.data.report && (
          <Card title={t("editor.check")}>
            <VerdictBadge report={preview.data.report} t={t} />
            <p className="mt-2 text-xs text-fg-3">{t("editor.checkNote")}</p>
            {preview.data.report.issues.length > 0 && <div className="mt-4"><ReportView report={preview.data.report} /></div>}
          </Card>
        )}

        {r.xmlDocumentId && r.pdfDocumentId && (
          <Card title={t("outgoing.files")}>
            <div className="flex flex-wrap gap-2">
              <a href={file(r.xmlDocumentId)}><Button><Download aria-hidden size={15} />{t("outgoing.downloadXml")}</Button></a>
              <a href={file(r.pdfDocumentId)}><Button><Download aria-hidden size={15} />{t("outgoing.downloadPdf")}</Button></a>
              <a href={`${file(r.xmlDocumentId, "readable.pdf")}?lang=${i18n.language}`}><Button variant="ghost"><Download aria-hidden size={15} />{t("outgoing.downloadReadable")}</Button></a>
              <a href={file(r.xmlDocumentId, "ubl")}><Button variant="ghost"><Download aria-hidden size={15} />{t("outgoing.downloadUbl")}</Button></a>
            </div>
            {r.report && <p className="mt-3 text-sm text-fg-2">{t("outgoing.validatedWith", { engine: r.report.engine })}</p>}
          </Card>
        )}
        {r.xmlDocumentId && <ReadableView url={`${file(r.xmlDocumentId, "view")}?lang=${i18n.language}`} />}
        {r.status === "draft" && <Card title={t("outgoing.lines")}><LinesTable lines={d.lines} /></Card>}
      </div>

      <Dialog open={confirm === "finalise"} onClose={() => setConfirm(null)} title={t("outgoing.finaliseTitle")}
        footer={<>
          <Link to="/ausgang/$id/bearbeiten" params={{ id }}><Button onClick={() => setConfirm(null)}><Pencil aria-hidden size={14} />{t("common.edit")}</Button></Link>
          <Button onClick={() => setConfirm(null)}>{t("common.cancel")}</Button>
          <Button variant="primary" disabled={act.isPending} onClick={() => act.mutate({ path: "finalise" })}>{act.isPending ? t("outgoing.finalising") : t("outgoing.finalise")}</Button>
        </>}>
        <div className="flex flex-col gap-3">
          {preview.data?.totals && (
            <KeyValue items={[
              [t("outgoing.buyer"), d.buyer?.name ?? "–"],
              [t("outgoing.lines"), String(d.lines?.length ?? 0)],
              [t("editor.gross"), <strong key="g" className="tabular">{money(preview.data.totals.gross, r.currency)}</strong>],
            ]} />
          )}
          {preview.data?.report && <VerdictBadge report={preview.data.report} t={t} />}
          <p className="text-base text-fg-2">{t("outgoing.finaliseText")}</p>
        </div>
      </Dialog>
      <Dialog open={confirm === "delete"} onClose={() => setConfirm(null)} title={t("outgoing.deleteTitle")}
        footer={<><Button onClick={() => setConfirm(null)}>{t("common.cancel")}</Button><Button variant="danger" onClick={() => act.mutate({ path: "", method: "del" })}>{t("common.delete")}</Button></>}>
        <p className="text-base text-fg-2">{t("outgoing.deleteText")}</p>
      </Dialog>
      <Dialog open={confirm === "send-email"} onClose={() => setConfirm(null)} title={t("outgoing.sendEmailTitle")}
        footer={<><Button onClick={() => setConfirm(null)}>{t("common.cancel")}</Button>
          <Button variant="primary" disabled={sendEmail.isPending} onClick={() => sendEmail.mutate()}>{sendEmail.isPending ? t("outgoing.sending") : t("outgoing.sendEmail")}</Button></>}>
        <p className="text-base text-fg-2">{t("outgoing.sendEmailText", { email: d.buyer?.email })}</p>
      </Dialog>
    </>
  );
}

export function ReadableView({ url }: { url: string }) {
  const { t } = useTranslation();
  return (
    <Card title={t("outgoing.readable")} bodyClass="p-0">
      <iframe title={t("outgoing.readable")} src={url} sandbox="" className="h-[640px] w-full rounded-b-card bg-white" />
    </Card>
  );
}

function LinesTable({ lines }: { lines: Outgoing["data"]["lines"] }) {
  const { t } = useTranslation();
  if (!lines?.length) return <p className="text-base text-fg-2">{t("editor.noLines")}</p>;
  return (
    <Table label={t("outgoing.lines")}>
      <thead><tr><th className={th}>{t("editor.item")}</th><th className={`${th} text-right`}>{t("editor.quantity")}</th><th className={th}>{t("editor.unit")}</th><th className={`${th} text-right`}>{t("editor.unitPrice")}</th><th className={`${th} text-right`}>{t("editor.vatRate")}</th></tr></thead>
      <tbody>{lines.map((l, i) => (
        <tr key={i}><td className={td}>{l.name}</td><td className={`${td} text-right`}>{l.quantity}</td><td className={`${td} text-fg-2`}>{t(`units.${l.unit}`, { defaultValue: l.unit })}</td><td className={`${td} text-right`}>{money(l.unitPrice)}</td><td className={`${td} text-right`}>{l.vatRate} %</td></tr>
      ))}</tbody>
    </Table>
  );
}
