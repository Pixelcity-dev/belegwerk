import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useBlocker, useNavigate, useParams } from "@tanstack/react-router";
import type { TFunction } from "i18next";
import { Plus, Trash2 } from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { api, type InvoiceData, type Line, type Org, type Outgoing, type Report, type Totals } from "../api";
import { Alert, Button, Card, ErrorState, Field, Input, KeyValue, Loading, PageHeader, Select, StatusChip, Textarea, errorText } from "../components/ui";
import { money, today } from "../format";
import { useSession } from "../session";
import { ReportView } from "./Validate";

export const UNITS = ["C62", "HUR", "DAY", "MON", "KGM", "MTR", "LTR", "LS"] as const;
export const VAT_CATEGORIES = ["S", "Z", "E", "AE", "K", "G", "O"] as const;
const needsReason = (c: string) => !["S", "Z"].includes(c);
const defaultRate = (c: string) => (c === "S" ? "19" : "0");

const emptyLine = (): Line => ({ name: "", quantity: "1", unit: "C62", unitPrice: "", vatCategory: "S", vatRate: "19" });
const blank = (): InvoiceData => ({ typeCode: "380", issueDate: today(), currency: "EUR", buyer: { country: "DE" }, lines: [emptyLine()] });

/** Drops empty strings so the API receives null instead of "" for optional fields. */
function clean<T>(v: T): T {
  if (Array.isArray(v)) return v.map(clean) as T;
  if (v && typeof v === "object") return Object.fromEntries(Object.entries(v).filter(([, x]) => x !== "" && x !== undefined).map(([k, x]) => [k, clean(x)])) as T;
  return v;
}

export type Preview = { totals: Totals | null; report: Report | null; missing: string[] };

/** "lines[2].name" -> looks up "fields.lines[].name" so one key covers every line index. */
export const missingFieldsLabel = (t: TFunction, missing: string[]) =>
  missing.map((m) => t(`fields.${m.replace(/\[\d+\]/, "[]")}`, { defaultValue: m })).join(", ");

export function InvoiceEditor() {
  const { t } = useTranslation();
  const { id } = useParams({ strict: false }) as { id?: string };
  const { base } = useSession();
  const existing = useQuery({ queryKey: ["invoice", base, id], enabled: !!id, queryFn: () => api.get<Outgoing>(`${base}/invoices/${id}`) });
  const org = useQuery({ queryKey: ["org", base], queryFn: () => api.get<Org>(base) });
  if (id && existing.isPending) return <Loading rows={6} />;
  if (existing.error) return <ErrorState error={existing.error} retry={existing.refetch} />;
  if (existing.data && existing.data.status !== "draft") return <Alert tone="warn">{t("editor.notDraft")}</Alert>;
  return <EditorForm key={id ?? "new"} id={id} initial={existing.data?.data ?? blank()} org={org.data} />;
}

function EditorForm({ id, initial, org }: { id?: string; initial: InvoiceData; org?: Org }) {
  const { t } = useTranslation();
  const { base } = useSession();
  const nav = useNavigate();
  const qc = useQueryClient();
  const [d, setD] = useState<InvoiceData>(initial);
  const dirtyRef = useRef(false); // a ref, not state: the blocker must see the reset right after a save
  const setDirty = (v: boolean) => { dirtyRef.current = v; };
  const [preview, setPreview] = useState<Preview | null>(null);
  const [showReport, setShowReport] = useState(false);
  const set = (patch: Partial<InvoiceData>) => { setD((x) => ({ ...x, ...patch })); setDirty(true); };
  const setBuyer = (k: string, v: string) => set({ buyer: { ...d.buyer, [k]: v } });
  const setLine = (i: number, patch: Partial<Line>) => set({ lines: d.lines.map((l, n) => (n === i ? { ...l, ...patch } : l)) });

  useBlocker({ shouldBlockFn: () => dirtyRef.current && !window.confirm(t("editor.leaveWarning")), enableBeforeUnload: () => dirtyRef.current });

  const body = useMemo(() => clean({ ...d, seller: null, payment: null }), [d]);
  const runPreview = useMutation({ mutationFn: () => api.post<Preview>(`${base}/invoices/preview`, body), onSuccess: setPreview });
  useEffect(() => {
    const h = setTimeout(() => runPreview.mutate(), 500);
    return () => clearTimeout(h);
  }, [body]); // eslint-disable-line react-hooks/exhaustive-deps

  const save = useMutation({
    mutationFn: () => (id ? api.put<Outgoing>(`${base}/invoices/${id}`, body) : api.post<Outgoing>(`${base}/invoices`, body)),
    onSuccess: (saved) => {
      setDirty(false);
      qc.invalidateQueries({ queryKey: ["invoices"] });
      qc.invalidateQueries({ queryKey: ["invoice", base, saved.id] });
      nav({ to: "/ausgang/$id", params: { id: saved.id } });
    },
  });

  const sellerMissing = org && (!org.street || !org.city || !org.vatId && !org.taxId || !org.contactName || !org.email || !org.iban);
  const credit = d.typeCode === "381";

  return (
    <>
      <PageHeader title={id ? t("editor.editTitle", { type: t(`typeCode.${d.typeCode ?? "380"}`) }) : t("editor.newTitle")} description={t("editor.description")}
        actions={<>
          <Button onClick={() => nav({ to: id ? "/ausgang/$id" : "/ausgang", params: id ? { id } : {} } as never)}>{t("common.cancel")}</Button>
          <Button variant="primary" disabled={save.isPending} onClick={() => save.mutate()}>{t("editor.saveDraft")}</Button>
        </>} />
      {save.error && <div className="mb-4"><Alert tone="bad">{errorText(t, save.error)}</Alert></div>}
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
        <div className="flex flex-col gap-4 lg:col-span-2">
          <Card title={t("editor.seller")}>
            {org ? <p className="text-base">{[org.name, org.street, [org.zip, org.city].filter(Boolean).join(" ")].filter(Boolean).join(", ")}</p> : <Loading rows={1} />}
            {sellerMissing && <div className="mt-3"><Alert tone="warn" title={t("editor.sellerIncomplete")}><Link to="/einstellungen/$tab" params={{ tab: "unternehmen" }} className="text-accent underline">{t("editor.completeSeller")}</Link></Alert></div>}
          </Card>

          <Card title={t("editor.buyer")}>
            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <Field label={t("editor.buyerName")} className="sm:col-span-2">{(p) => <Input {...p} required value={d.buyer?.name ?? ""} onChange={(e) => setBuyer("name", e.target.value)} />}</Field>
              <Field label={t("company.street")} className="sm:col-span-2">{(p) => <Input {...p} value={d.buyer?.street ?? ""} onChange={(e) => setBuyer("street", e.target.value)} />}</Field>
              <Field label={t("company.zip")}>{(p) => <Input {...p} value={d.buyer?.zip ?? ""} onChange={(e) => setBuyer("zip", e.target.value)} />}</Field>
              <Field label={t("company.city")}>{(p) => <Input {...p} value={d.buyer?.city ?? ""} onChange={(e) => setBuyer("city", e.target.value)} />}</Field>
              <Field label={t("company.country")} hint={t("company.countryHint")}>{(p) => <Input {...p} maxLength={2} value={d.buyer?.country ?? ""} onChange={(e) => setBuyer("country", e.target.value.toUpperCase())} />}</Field>
              <Field label={t("editor.buyerVat")}>{(p) => <Input {...p} value={d.buyer?.vatId ?? ""} onChange={(e) => setBuyer("vatId", e.target.value)} />}</Field>
              <Field label={t("editor.buyerEmail")} hint={t("editor.buyerEmailHint")} className="sm:col-span-2">{(p) => <Input {...p} type="email" value={d.buyer?.email ?? ""} onChange={(e) => setBuyer("email", e.target.value)} />}</Field>
            </div>
          </Card>

          <Card title={t("editor.invoiceData")}>
            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <Field label={t("outgoing.issueDate")}>{(p) => <Input {...p} type="date" required value={d.issueDate ?? ""} onChange={(e) => set({ issueDate: e.target.value })} />}</Field>
              <Field label={t("editor.dueDate")} hint={t("editor.dueHint", { days: org?.paymentDays ?? 30 })}>{(p) => <Input {...p} type="date" value={d.dueDate ?? ""} onChange={(e) => set({ dueDate: e.target.value })} />}</Field>
              <Field label={t("editor.deliveryDate")}>{(p) => <Input {...p} type="date" value={d.deliveryDate ?? ""} onChange={(e) => set({ deliveryDate: e.target.value })} />}</Field>
              <Field label={t("editor.buyerReference")} hint={t("editor.buyerReferenceHint")}>{(p) => <Input {...p} value={d.buyerReference ?? ""} onChange={(e) => set({ buyerReference: e.target.value })} />}</Field>
              <Field label={t("editor.orderReference")}>{(p) => <Input {...p} value={d.orderReference ?? ""} onChange={(e) => set({ orderReference: e.target.value })} />}</Field>
              {credit && <Field label={t("editor.precedingInvoice")}>{(p) => <Input {...p} value={d.precedingInvoice ?? ""} disabled />}</Field>}
              <Field label={t("editor.paymentTerms")} hint={org?.paymentTerms ? t("editor.paymentTermsDefault", { text: org.paymentTerms }) : undefined} className="sm:col-span-2">
                {(p) => <Input {...p} value={d.paymentTerms ?? ""} onChange={(e) => set({ paymentTerms: e.target.value })} />}</Field>
              <Field label={t("editor.note")} className="sm:col-span-2">{(p) => <Textarea {...p} value={d.note ?? ""} onChange={(e) => set({ note: e.target.value })} />}</Field>
            </div>
          </Card>

          <Card title={t("outgoing.lines")} actions={<Button size="sm" onClick={() => set({ lines: [...d.lines, emptyLine()] })}><Plus aria-hidden size={14} />{t("editor.addLine")}</Button>}>
            <ol className="flex flex-col gap-4">
              {d.lines.map((l, i) => (
                <li key={i} className="rounded-card border border-line p-3">
                  <fieldset>
                    <legend className="sr-only">{t("editor.lineN", { n: i + 1 })}</legend>
                    <div className="grid grid-cols-2 gap-3 sm:grid-cols-12">
                      <Field label={t("editor.item")} className="col-span-2 sm:col-span-6">{(p) => <Input {...p} value={l.name} onChange={(e) => setLine(i, { name: e.target.value })} />}</Field>
                      <Field label={t("editor.quantity")} className="sm:col-span-2">{(p) => <Input {...p} inputMode="decimal" className="text-right tabular" value={l.quantity} onChange={(e) => setLine(i, { quantity: e.target.value.replace(",", ".") })} />}</Field>
                      <Field label={t("editor.unit")} className="sm:col-span-4">{(p) => (
                        <Select {...p} value={l.unit} onChange={(e) => setLine(i, { unit: e.target.value })}>
                          {UNITS.map((u) => <option key={u} value={u}>{t(`units.${u}`)}</option>)}
                        </Select>)}</Field>
                      <Field label={t("editor.unitPrice")} hint={t("editor.netHint")} className="sm:col-span-3">{(p) => <Input {...p} inputMode="decimal" className="text-right tabular" value={l.unitPrice} onChange={(e) => setLine(i, { unitPrice: e.target.value.replace(",", ".") })} />}</Field>
                      <Field label={t("editor.vatCategory")} className="col-span-2 sm:col-span-5">{(p) => (
                        <Select {...p} value={l.vatCategory} onChange={(e) => setLine(i, { vatCategory: e.target.value, vatRate: defaultRate(e.target.value) })}>
                          {VAT_CATEGORIES.map((c) => <option key={c} value={c}>{t(`vat.${c}`)}</option>)}
                        </Select>)}</Field>
                      <Field label={t("editor.vatRate")} className="sm:col-span-2">{(p) => <Input {...p} inputMode="decimal" className="text-right tabular" disabled={l.vatCategory !== "S"} value={l.vatRate} onChange={(e) => setLine(i, { vatRate: e.target.value.replace(",", ".") })} />}</Field>
                      <div className="flex items-end sm:col-span-2">
                        <Button variant="ghost" disabled={d.lines.length === 1} onClick={() => set({ lines: d.lines.filter((_, n) => n !== i) })} aria-label={t("editor.removeLine", { n: i + 1 })}><Trash2 aria-hidden size={15} /></Button>
                      </div>
                      {needsReason(l.vatCategory) && (
                        <Field label={t("editor.exemptionReason")} hint={t("editor.exemptionHint")} className="col-span-2 sm:col-span-12">
                          {(p) => <Input {...p} value={l.exemptionReason ?? ""} onChange={(e) => setLine(i, { exemptionReason: e.target.value })} />}</Field>
                      )}
                    </div>
                  </fieldset>
                </li>
              ))}
            </ol>
          </Card>
        </div>

        <div className="flex flex-col gap-4 lg:sticky lg:top-20 lg:self-start">
          <Card title={t("editor.totals")}>
            {preview?.totals ? (
              <>
                <KeyValue items={[
                  [t("editor.net"), money(preview.totals.net, d.currency)],
                  ...preview.totals.breakdown.map((b) => [t("editor.vatAt", { rate: Number(b.rate) }), money(b.amount, d.currency)] as [string, string]),
                  [t("editor.gross"), <strong key="g" className="tabular text-md">{money(preview.totals.gross, d.currency)}</strong>],
                ]} />
                <p className="mt-3 text-xs text-fg-3">{t("editor.roundingNote")}</p>
              </>
            ) : <p className="text-base text-fg-2">{t("editor.totalsPending")}</p>}
          </Card>
          <Card title={t("editor.check")}>
            <div aria-live="polite">
              {!preview ? <Loading rows={2} /> : preview.missing.length > 0 ? (
                <Alert tone="warn" title={t("editor.incomplete")}>{missingFieldsLabel(t, preview.missing)}</Alert>
              ) : preview.report && (
                <div className="flex flex-col gap-3">
                  <div className="flex items-center gap-2"><StatusChip status={preview.report.verdict} label={t(`verdict.${preview.report.verdict}`)} />
                    <span className="text-sm text-fg-2 tabular">{t("report.counts", { errors: preview.report.issues.filter((x) => x.severity === "error").length, warnings: preview.report.issues.filter((x) => x.severity === "warning").length })}</span></div>
                  <p className="text-xs text-fg-3">{t("editor.checkNote")}</p>
                  {preview.report.issues.length > 0 && <Button size="sm" variant="ghost" aria-expanded={showReport} onClick={() => setShowReport(!showReport)}>{showReport ? t("editor.hideIssues") : t("editor.showIssues")}</Button>}
                </div>
              )}
              {runPreview.error && <Alert tone="bad">{errorText(t, runPreview.error)}</Alert>}
            </div>
          </Card>
        </div>
      </div>
      {showReport && preview?.report && <div className="mt-4"><Card title={t("validate.reportTitle")}><ReportView report={preview.report} /></Card></div>}
    </>
  );
}
