import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useBlocker, useParams } from "@tanstack/react-router";
import { Copy, Plus, Trash2 } from "lucide-react";
import { useEffect, useRef, useState, type FormEvent, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { api, type Org, type Role } from "../api";
import {
  Alert, Button, Card, Check, Dialog, Empty, ErrorState, Field, Input, Loading, Mono, PageHeader, Select, StatusChip, Table, cx, errorText, td, th, useToast,
} from "../components/ui";
import { dateTime } from "../format";
import { useSession } from "../session";

const tabs = ["profil", "unternehmen", "rechnungen", "mitglieder", "postfaecher", "archiv", "plan"] as const;
type Tab = (typeof tabs)[number];

export function SettingsPage() {
  const { t } = useTranslation();
  const { tab = "profil" } = useParams({ strict: false }) as { tab?: Tab };
  const current: Tab = tabs.includes(tab) ? tab : "profil";
  return (
    <>
      <PageHeader title={t("settings.title")} />
      <div className="flex flex-col gap-6 md:flex-row">
        <nav aria-label={t("settings.sections")} className="md:w-60 md:shrink-0">
          <ul className="flex gap-1 overflow-x-auto md:flex-col md:overflow-visible">
            {tabs.map((k) => (
              <li key={k}><Link to="/einstellungen/$tab" params={{ tab: k }} aria-current={current === k ? "page" : undefined}
                className={cx("block h-8 rounded-ctl px-2.5 leading-8 whitespace-nowrap", current === k ? "bg-accent-subtle font-medium text-accent" : "text-fg-2 hover:bg-subtle hover:text-fg")}>
                {t(`settings.tabs.${k}`)}</Link></li>
            ))}
          </ul>
        </nav>
        <div className="min-w-0 flex-1">
          {current === "profil" && <ProfileSettings />}
          {current === "unternehmen" && <CompanySettings />}
          {current === "rechnungen" && <InvoiceSettings />}
          {current === "mitglieder" && <MemberSettings />}
          {current === "postfaecher" && <MailboxSettings />}
          {current === "archiv" && <ArchiveSettings />}
          {current === "plan" && <PlanSettings />}
        </div>
      </div>
    </>
  );
}

export function Section({ title, description, children, onSubmit, saving, dirty, error, readOnly }: {
  title: string; description?: string; children: ReactNode; onSubmit?: (e: FormEvent) => void; saving?: boolean; dirty?: boolean; error?: unknown; readOnly?: boolean;
}) {
  const { t } = useTranslation();
  return (
    <form onSubmit={onSubmit} className="rounded-card border border-line bg-surface">
      <header className="border-b border-line px-5 py-4">
        <h2 className="text-md font-semibold">{title}</h2>
        {description && <p className="mt-0.5 text-base text-fg-2">{description}</p>}
      </header>
      <div className="flex flex-col gap-4 p-5">
        {readOnly && <Alert>{t("settings.readOnly")}</Alert>}
        {children}
        {!!error && <Alert tone="bad">{errorText(t, error)}</Alert>}
      </div>
      {onSubmit && !readOnly && (
        <footer className="flex items-center justify-end gap-3 border-t border-line px-5 py-3">
          {dirty && <span className="text-sm text-fg-2">{t("settings.unsaved")}</span>}
          <Button type="submit" variant="primary" disabled={saving || !dirty}>{saving ? t("settings.saving") : t("settings.save")}</Button>
        </footer>
      )}
    </form>
  );
}

/** Edits a subset of organisation fields with one Save, unsaved-changes protection, toast and audit (server side). */
export function useOrgForm<K extends keyof Org>(base: string, keys: readonly K[], onDone?: () => void) {
  const { t } = useTranslation();
  const qc = useQueryClient();
  const toast = useToast();
  const org = useQuery({ queryKey: ["org", base], queryFn: () => api.get<Org>(base) });
  const [values, setValues] = useState<Partial<Pick<Org, K>>>({});
  const [dirty, setDirtyState] = useState(false);
  const dirtyRef = useRef(false); // the blocker reads the ref: state is stale right after a save
  const setDirty = (v: boolean) => { dirtyRef.current = v; setDirtyState(v); };
  useEffect(() => {
    if (org.data && !dirty) setValues(Object.fromEntries(keys.map((k) => [k, org.data[k]])) as Partial<Pick<Org, K>>);
  }, [org.data]); // eslint-disable-line react-hooks/exhaustive-deps
  useBlocker({ shouldBlockFn: () => dirtyRef.current && !window.confirm(t("settings.leaveWarning")), enableBeforeUnload: () => dirtyRef.current });
  const save = useMutation({
    mutationFn: () => api.patch<Org>(base, Object.fromEntries(Object.entries(values).map(([k, v]) => [k, v === "" ? null : v]))),
    onSuccess: (o) => { setDirty(false); qc.setQueryData(["org", base], o); toast("ok", t("settings.saved")); onDone?.(); },
  });
  return {
    ready: !!org.data, loadError: org.error, values, dirty, saving: save.isPending, error: save.error,
    set: <F extends K>(k: F, v: Org[F]) => { setValues((x) => ({ ...x, [k]: v })); setDirty(true); },
    submit: (e: FormEvent) => { e.preventDefault(); if (dirty) save.mutate(); else onDone?.(); },
  };
}

const companyKeys = ["name", "street", "zip", "city", "country", "vatId", "taxId", "email", "contactName", "contactPhone", "contactEmail", "iban", "bic"] as const;
export const useCompanyForm = (base: string, onDone?: () => void) => useOrgForm(base, companyKeys, onDone);

export function CompanyFields({ f, disabled }: { f: ReturnType<typeof useCompanyForm>; disabled?: boolean }) {
  const { t } = useTranslation();
  const text = (k: (typeof companyKeys)[number], label: string, extra: { hint?: string; type?: string; span?: boolean; required?: boolean } = {}) => (
    <Field key={k} label={label} hint={extra.hint} className={extra.span ? "sm:col-span-2" : undefined}>
      {(p) => <Input {...p} type={extra.type ?? "text"} required={extra.required} disabled={disabled} value={(f.values[k] as string | null) ?? ""} onChange={(e) => f.set(k, e.target.value)} />}
    </Field>
  );
  return (
    <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
      {text("name", t("company.name"), { span: true, required: true })}
      {text("street", t("company.street"), { span: true })}
      {text("zip", t("company.zip"))}
      {text("city", t("company.city"))}
      {text("country", t("company.country"), { hint: t("company.countryHint") })}
      {text("vatId", t("company.vatId"), { hint: t("company.vatIdHint") })}
      {text("taxId", t("company.taxId"))}
      {text("email", t("company.email"), { type: "email", hint: t("company.emailHint") })}
      {text("contactName", t("company.contactName"))}
      {text("contactPhone", t("company.contactPhone"))}
      {text("contactEmail", t("company.contactEmail"), { type: "email" })}
      {text("iban", t("company.iban"), { hint: t("company.ibanHint") })}
      {text("bic", t("company.bic"))}
    </div>
  );
}

function CompanySettings() {
  const { t } = useTranslation();
  const { base, can } = useSession();
  const f = useCompanyForm(base);
  if (f.loadError) return <ErrorState error={f.loadError} />;
  if (!f.ready) return <Loading rows={6} />;
  const ro = !can("settings.manage");
  return (
    <Section title={t("settings.tabs.unternehmen")} description={t("company.description")} onSubmit={f.submit} saving={f.saving} dirty={f.dirty} error={f.error} readOnly={ro}>
      <CompanyFields f={f} disabled={ro} />
    </Section>
  );
}

function InvoiceSettings() {
  const { t } = useTranslation();
  const { base, can } = useSession();
  const f = useOrgForm(base, ["paymentDays", "paymentTerms", "numberPattern", "xmlSyntax", "warningsAsErrors", "fourEyes"] as const);
  if (!f.ready) return <Loading rows={6} />;
  const ro = !can("settings.manage");
  const pattern = f.values.numberPattern ?? "";
  const example = /\{N+\}/.test(pattern) ? pattern.replace("{YYYY}", String(new Date().getFullYear())).replace("{YY}", String(new Date().getFullYear()).slice(2)).replace(/\{(N+)\}/, (_, n: string) => "1".padStart(n.length, "0")) : null;
  return (
    <Section title={t("settings.tabs.rechnungen")} description={t("invoiceSettings.description")} onSubmit={f.submit} saving={f.saving} dirty={f.dirty} error={f.error} readOnly={ro}>
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        <Field label={t("invoiceSettings.paymentDays")}>{(p) => <Input {...p} type="number" min={0} max={365} disabled={ro} value={f.values.paymentDays ?? 30} onChange={(e) => f.set("paymentDays", Number(e.target.value))} />}</Field>
        <Field label={t("invoiceSettings.xmlSyntax")} hint={t("invoiceSettings.xmlSyntaxHint")}>{(p) => (
          <Select {...p} disabled={ro} value={f.values.xmlSyntax ?? "CII"} onChange={(e) => f.set("xmlSyntax", e.target.value as Org["xmlSyntax"])}>
            <option value="CII">{t("invoiceSettings.cii")}</option><option value="UBL">{t("invoiceSettings.ubl")}</option>
          </Select>)}</Field>
        <Field label={t("invoiceSettings.paymentTerms")} className="sm:col-span-2">{(p) => <Input {...p} disabled={ro} value={f.values.paymentTerms ?? ""} onChange={(e) => f.set("paymentTerms", e.target.value)} />}</Field>
        <Field label={t("invoiceSettings.numberPattern")} hint={example ? t("invoiceSettings.patternExample", { example }) : t("invoiceSettings.patternHelp")} error={example ? null : t("errors.invalid_pattern")}>
          {(p) => <Input {...p} disabled={ro} className="font-mono" value={pattern} onChange={(e) => f.set("numberPattern", e.target.value)} />}</Field>
      </div>
      <div className="flex flex-col gap-3 border-t border-line pt-4">
        <Check label={t("invoiceSettings.warningsAsErrors")} hint={t("invoiceSettings.warningsAsErrorsHint")} disabled={ro} checked={!!f.values.warningsAsErrors} onChange={(e) => f.set("warningsAsErrors", e.target.checked)} />
        <Check label={t("invoiceSettings.fourEyes")} hint={t("invoiceSettings.fourEyesHint")} disabled={ro} checked={!!f.values.fourEyes} onChange={(e) => f.set("fourEyes", e.target.checked)} />
      </div>
    </Section>
  );
}

function ArchiveSettings() {
  const { t } = useTranslation();
  const { base, can } = useSession();
  const f = useOrgForm(base, ["retentionYears"] as const);
  if (!f.ready) return <Loading rows={3} />;
  const ro = !can("settings.manage");
  return (
    <Section title={t("settings.tabs.archiv")} description={t("archiveSettings.description")} onSubmit={f.submit} saving={f.saving} dirty={f.dirty} error={f.error} readOnly={ro}>
      <Alert tone="warn" title={t("archiveSettings.adviserTitle")}>{t("archiveSettings.adviserText")}</Alert>
      <Field label={t("archiveSettings.years")} hint={t("archiveSettings.yearsHint")} className="max-w-xs">
        {(p) => <Input {...p} type="number" min={1} max={30} disabled={ro} value={f.values.retentionYears ?? 8} onChange={(e) => f.set("retentionYears", Number(e.target.value))} />}</Field>
      <p className="text-sm text-fg-2">{t("archiveSettings.noDeletion")}</p>
    </Section>
  );
}

function ProfileSettings() {
  const { t, i18n } = useTranslation();
  const { me } = useSession();
  const qc = useQueryClient();
  const toast = useToast();
  const [name, setName] = useState(me.name);
  const [lang, setLang] = useState(me.language);
  const [reduce, setReduce] = useState(() => localStorage.getItem("bw.reduceMotion") === "1");
  const dirty = name !== me.name || lang !== me.language;
  const save = useMutation({
    mutationFn: () => api.patch("/api/v1/me", { name, language: lang }),
    onSuccess: () => { i18n.changeLanguage(lang); qc.invalidateQueries({ queryKey: ["me"] }); toast("ok", t("settings.saved")); },
  });
  const [pw, setPw] = useState({ current: "", password: "" });
  const changePw = useMutation({
    mutationFn: () => api.post("/api/v1/me/password", pw),
    onSuccess: () => { setPw({ current: "", password: "" }); qc.invalidateQueries({ queryKey: ["sessions"] }); toast("ok", t("profile.passwordChanged")); },
  });
  const sessions = useQuery({ queryKey: ["sessions"], queryFn: () => api.get<{ id: string; ip: string | null; userAgent: string | null; createdAt: string; current: boolean }[]>("/api/v1/me/sessions") });
  const revoke = useMutation({ mutationFn: (id: string) => api.del(`/api/v1/me/sessions/${id}`), onSuccess: () => qc.invalidateQueries({ queryKey: ["sessions"] }) });
  return (
    <div className="flex flex-col gap-6">
      <Section title={t("profile.title")} description={me.email} onSubmit={(e) => { e.preventDefault(); save.mutate(); }} saving={save.isPending} dirty={dirty} error={save.error}>
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <Field label={t("auth.name")}>{(p) => <Input {...p} value={name} onChange={(e) => setName(e.target.value)} />}</Field>
          <Field label={t("settings.language")}>{(p) => (
            <Select {...p} value={lang} onChange={(e) => setLang(e.target.value as "de" | "en")}><option value="de">Deutsch</option><option value="en">English</option></Select>)}</Field>
        </div>
        <Check label={t("profile.reduceMotion")} hint={t("profile.reduceMotionHint")} checked={reduce} onChange={(e) => {
          setReduce(e.target.checked);
          localStorage.setItem("bw.reduceMotion", e.target.checked ? "1" : "0");
          document.documentElement.classList.toggle("reduce-motion", e.target.checked);
        }} />
      </Section>
      <Section title={t("profile.password")} onSubmit={(e) => { e.preventDefault(); changePw.mutate(); }} saving={changePw.isPending} dirty={!!pw.current && pw.password.length >= 12} error={changePw.error}>
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <Field label={t("profile.currentPassword")}>{(p) => <Input {...p} type="password" autoComplete="current-password" value={pw.current} onChange={(e) => setPw({ ...pw, current: e.target.value })} />}</Field>
          <Field label={t("profile.newPassword")} hint={t("auth.passwordRule")}>{(p) => <Input {...p} type="password" autoComplete="new-password" minLength={12} value={pw.password} onChange={(e) => setPw({ ...pw, password: e.target.value })} />}</Field>
        </div>
        <p className="text-sm text-fg-2">{t("profile.passwordNote")}</p>
      </Section>
      <TwoFactor />
      <Card title={t("profile.sessions")} bodyClass="p-0">
        {!sessions.data ? <div className="p-4"><Loading /></div> : (
          <Table label={t("profile.sessions")}>
            <thead><tr><th className={th}>{t("profile.device")}</th><th className={th}>{t("audit.ip")}</th><th className={th}>{t("profile.since")}</th><th className={th}><span className="sr-only">{t("common.actions")}</span></th></tr></thead>
            <tbody>{sessions.data.map((s) => (
              <tr key={s.id}>
                <td className={`${td} max-w-72 truncate`} title={s.userAgent ?? ""}>{s.userAgent ?? "–"}{s.current && <span className="ml-2"><StatusChip status="ok" label={t("profile.thisSession")} /></span>}</td>
                <td className={td}><Mono>{s.ip ?? "–"}</Mono></td>
                <td className={`${td} text-fg-2`}>{dateTime(s.createdAt)}</td>
                <td className={`${td} text-right`}>{!s.current && <Button size="sm" variant="ghost" onClick={() => revoke.mutate(s.id)}>{t("profile.revoke")}</Button>}</td>
              </tr>))}</tbody>
          </Table>
        )}
      </Card>
    </div>
  );
}

interface Member { id: string; name: string; email: string; role: Role; createdAt: string }
interface Invitation { id: string; email: string; role: Role; expiresAt: string }

function MemberSettings() {
  const { t } = useTranslation();
  const { base, can, me, org } = useSession();
  const qc = useQueryClient();
  const toast = useToast();
  const manage = can("members.manage");
  const members = useQuery({ queryKey: ["members", base], queryFn: () => api.get<Member[]>(`${base}/members`) });
  const invites = useQuery({ queryKey: ["invitations", base], enabled: manage, queryFn: () => api.get<Invitation[]>(`${base}/invitations`) });
  const [email, setEmail] = useState("");
  const [role, setRole] = useState<Role>("member");
  const [link, setLink] = useState<string | null>(null);
  const [removing, setRemoving] = useState<Member | null>(null);
  const refresh = () => { qc.invalidateQueries({ queryKey: ["members"] }); qc.invalidateQueries({ queryKey: ["invitations"] }); };
  const invite = useMutation({ mutationFn: () => api.post<{ link: string }>(`${base}/invitations`, { email, role }), onSuccess: (r) => { setLink(r.link); setEmail(""); refresh(); } });
  const change = useMutation({ mutationFn: (a: { id: string; role: Role }) => api.patch(`${base}/members/${a.id}`, { role: a.role }), onSuccess: () => { refresh(); toast("ok", t("members.roleChanged")); } });
  const remove = useMutation({ mutationFn: (id: string) => api.del(`${base}/members/${id}`), onSuccess: () => { setRemoving(null); refresh(); } });
  const revoke = useMutation({ mutationFn: (id: string) => api.del(`${base}/invitations/${id}`), onSuccess: refresh });
  const roles: Role[] = org.role === "owner" ? ["owner", "admin", "member", "viewer", "auditor"] : ["admin", "member", "viewer", "auditor"];
  return (
    <div className="flex flex-col gap-6">
      <Card title={t("settings.tabs.mitglieder")} bodyClass="p-0">
        {(change.error || remove.error) && <div className="p-4"><Alert tone="bad">{errorText(t, change.error ?? remove.error)}</Alert></div>}
        {!members.data ? <div className="p-4"><Loading /></div> : (
          <Table label={t("settings.tabs.mitglieder")}>
            <thead><tr><th className={th}>{t("auth.name")}</th><th className={th}>{t("auth.email")}</th><th className={th}>{t("members.role")}</th><th className={th}><span className="sr-only">{t("common.actions")}</span></th></tr></thead>
            <tbody>{members.data.map((m) => (
              <tr key={m.id}>
                <td className={td}>{m.name}{m.id === me.id && <span className="ml-1.5 text-xs text-fg-3">{t("members.you")}</span>}</td>
                <td className={`${td} text-fg-2`}>{m.email}</td>
                <td className={td}>
                  {manage && (m.role !== "owner" || org.role === "owner")
                    ? <Select aria-label={t("members.roleOf", { name: m.name })} value={m.role} onChange={(e) => change.mutate({ id: m.id, role: e.target.value as Role })} className="w-36">
                        {roles.map((r) => <option key={r} value={r}>{t(`roles.${r}`)}</option>)}</Select>
                    : t(`roles.${m.role}`)}
                </td>
                <td className={`${td} text-right`}>{manage && m.id !== me.id && (m.role !== "owner" || org.role === "owner") &&
                  <Button size="sm" variant="ghost" onClick={() => setRemoving(m)} aria-label={t("members.removeName", { name: m.name })}><Trash2 aria-hidden size={14} /></Button>}</td>
              </tr>))}</tbody>
          </Table>
        )}
      </Card>
      <p className="-mt-3 text-sm text-fg-2">{t("members.rolesHelp")}</p>
      {manage && (
        <Section title={t("members.invite")} description={t("members.inviteText")} onSubmit={(e) => { e.preventDefault(); invite.mutate(); }} saving={invite.isPending} dirty={!!email} error={invite.error}>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-[1fr_12rem]">
            <Field label={t("auth.email")}>{(p) => <Input {...p} type="email" required value={email} onChange={(e) => setEmail(e.target.value)} />}</Field>
            <Field label={t("members.role")}>{(p) => (
              <Select {...p} value={role} onChange={(e) => setRole(e.target.value as Role)}>{["admin", "member", "viewer", "auditor"].map((r) => <option key={r} value={r}>{t(`roles.${r}`)}</option>)}</Select>)}</Field>
          </div>
          {link && (
            <Alert tone="ok" title={t("members.linkTitle")}>
              <p className="mb-2">{t("members.linkText")}</p>
              <div className="flex items-center gap-2"><Mono className="block min-w-0 flex-1 truncate rounded-ctl border border-line bg-surface px-2 py-1">{link}</Mono>
                <Button size="sm" onClick={() => { navigator.clipboard?.writeText(link); toast("ok", t("common.copied")); }}><Copy aria-hidden size={14} />{t("common.copy")}</Button></div>
            </Alert>
          )}
          {invites.data && invites.data.length > 0 && (
            <div>
              <h3 className="mb-2 text-sm font-medium">{t("members.pending")}</h3>
              <ul className="divide-y divide-line rounded-card border border-line">{invites.data.map((i) => (
                <li key={i.id} className="flex items-center gap-3 px-3 py-2 text-base">
                  <span className="flex-1 truncate">{i.email}</span><span className="text-fg-2">{t(`roles.${i.role}`)}</span>
                  <span className="text-xs text-fg-3">{t("members.expires", { date: dateTime(i.expiresAt) })}</span>
                  <Button size="sm" variant="ghost" onClick={() => revoke.mutate(i.id)}>{t("members.revoke")}</Button>
                </li>))}</ul>
            </div>
          )}
        </Section>
      )}
      <Dialog open={!!removing} onClose={() => setRemoving(null)} title={t("members.removeTitle")}
        footer={<><Button onClick={() => setRemoving(null)}>{t("common.cancel")}</Button><Button variant="danger" onClick={() => removing && remove.mutate(removing.id)}>{t("members.remove")}</Button></>}>
        <p className="text-base text-fg-2">{t("members.removeText", { name: removing?.name })}</p>
      </Dialog>
    </div>
  );
}

interface Mailbox { id: string; name: string; host: string; port: number; tls: boolean; username: string; folder: string; processedFolder: string | null; pollMinutes: number; enabled: boolean; lastPollAt: string | null; lastError: string | null; processedCount: number }
const emptyMailbox = { name: "", host: "", port: 993, tls: true, username: "", password: "", folder: "INBOX", processedFolder: "", pollMinutes: 5 };

function MailboxSettings() {
  const { t } = useTranslation();
  const { base, can } = useSession();
  const qc = useQueryClient();
  const toast = useToast();
  const manage = can("settings.manage");
  const list = useQuery({ queryKey: ["mailboxes", base], enabled: manage, queryFn: () => api.get<Mailbox[]>(`${base}/mailboxes`) });
  const [form, setForm] = useState<typeof emptyMailbox | null>(null);
  const [deleting, setDeleting] = useState<Mailbox | null>(null);
  const [confirmText, setConfirmText] = useState("");
  const refresh = () => qc.invalidateQueries({ queryKey: ["mailboxes"] });
  const create = useMutation({ mutationFn: () => api.post(`${base}/mailboxes`, form), onSuccess: () => { setForm(null); refresh(); toast("ok", t("mailbox.created")); } });
  const test = useMutation({ mutationFn: (id: string) => api.post<{ ok: boolean; error?: string }>(`${base}/mailboxes/${id}/test`), onSuccess: (r) => toast(r.ok ? "ok" : "bad", r.ok ? t("mailbox.testOk") : t("mailbox.testFailed", { error: r.error })) });
  const poll = useMutation({ mutationFn: (id: string) => api.post<{ ingested: number }>(`${base}/mailboxes/${id}/poll`), onSuccess: (r) => { refresh(); qc.invalidateQueries({ queryKey: ["inbox"] }); toast("ok", t("mailbox.polled", { count: r.ingested })); } });
  const toggle = useMutation({ mutationFn: (m: Mailbox) => api.patch(`${base}/mailboxes/${m.id}`, { enabled: !m.enabled }), onSuccess: refresh });
  const del = useMutation({ mutationFn: (id: string) => api.del(`${base}/mailboxes/${id}`), onSuccess: () => { setDeleting(null); setConfirmText(""); refresh(); } });
  if (!manage) return <Alert>{t("settings.readOnly")}</Alert>;
  const err = test.error ?? poll.error ?? toggle.error ?? del.error;
  return (
    <div className="flex flex-col gap-6">
      <Card title={t("settings.tabs.postfaecher")} bodyClass="p-0" actions={!form && <Button size="sm" onClick={() => setForm({ ...emptyMailbox })}><Plus aria-hidden size={14} />{t("mailbox.add")}</Button>}>
        {!!err && <div className="p-4"><Alert tone="bad">{errorText(t, err)}</Alert></div>}
        {list.isPending ? <div className="p-4"><Loading /></div> : list.error ? <div className="p-4"><ErrorState error={list.error} retry={list.refetch} /></div>
          : list.data.length === 0 ? <Empty title={t("mailbox.empty")} text={t("mailbox.emptyText")} /> : (
            <ul className="divide-y divide-line">{list.data.map((m) => (
              <li key={m.id} className="flex flex-col gap-2 px-4 py-3 sm:flex-row sm:items-center">
                <div className="min-w-0 flex-1">
                  <p className="text-base font-medium">{m.name} <span className="font-normal text-fg-2">· {m.username}@{m.host}</span></p>
                  <p className="text-xs text-fg-3">{t("mailbox.stats", { count: m.processedCount, minutes: m.pollMinutes })} · {m.lastPollAt ? `${t("dashboard.lastPoll")} ${dateTime(m.lastPollAt)}` : t("mailbox.neverPolled")}</p>
                  {m.lastError && <p className="mt-1 text-xs text-bad">{m.lastError}</p>}
                </div>
                <StatusChip status={!m.enabled ? "cancelled" : m.lastError ? "failed" : "ok"} label={!m.enabled ? t("mailbox.paused") : m.lastError ? t("status.failed") : t("mailbox.active")} />
                <div className="flex flex-wrap gap-1">
                  <Button size="sm" onClick={() => test.mutate(m.id)} disabled={test.isPending}>{t("mailbox.test")}</Button>
                  <Button size="sm" onClick={() => poll.mutate(m.id)} disabled={poll.isPending || !m.enabled}>{t("mailbox.pollNow")}</Button>
                  <Button size="sm" variant="ghost" onClick={() => toggle.mutate(m)}>{m.enabled ? t("mailbox.pause") : t("mailbox.resume")}</Button>
                  <Button size="sm" variant="ghost" onClick={() => setDeleting(m)} aria-label={t("mailbox.deleteName", { name: m.name })}><Trash2 aria-hidden size={14} /></Button>
                </div>
              </li>))}</ul>
          )}
      </Card>
      {form && (
        <Section title={t("mailbox.add")} description={t("mailbox.addText")} onSubmit={(e) => { e.preventDefault(); create.mutate(); }} saving={create.isPending} dirty={!!form.host && !!form.username && !!form.password} error={create.error}>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <Field label={t("mailbox.name")} className="sm:col-span-2">{(p) => <Input {...p} required placeholder="Rechnungseingang" value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} />}</Field>
            <Field label={t("mailbox.host")}>{(p) => <Input {...p} required placeholder="imap.example.com" value={form.host} onChange={(e) => setForm({ ...form, host: e.target.value })} />}</Field>
            <Field label={t("mailbox.port")}>{(p) => <Input {...p} type="number" required value={form.port} onChange={(e) => setForm({ ...form, port: Number(e.target.value) })} />}</Field>
            <Field label={t("mailbox.username")}>{(p) => <Input {...p} required autoComplete="off" value={form.username} onChange={(e) => setForm({ ...form, username: e.target.value })} />}</Field>
            <Field label={t("mailbox.password")} hint={t("mailbox.passwordHint")}>{(p) => <Input {...p} type="password" required autoComplete="new-password" value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} />}</Field>
            <Field label={t("mailbox.folder")}>{(p) => <Input {...p} value={form.folder} onChange={(e) => setForm({ ...form, folder: e.target.value })} />}</Field>
            <Field label={t("mailbox.processedFolder")} hint={t("mailbox.processedFolderHint")}>{(p) => <Input {...p} value={form.processedFolder} onChange={(e) => setForm({ ...form, processedFolder: e.target.value })} />}</Field>
            <Field label={t("mailbox.pollMinutes")}>{(p) => <Input {...p} type="number" min={1} max={1440} value={form.pollMinutes} onChange={(e) => setForm({ ...form, pollMinutes: Number(e.target.value) })} />}</Field>
          </div>
          <Check label={t("mailbox.tls")} hint={t("mailbox.tlsHint")} checked={form.tls} onChange={(e) => setForm({ ...form, tls: e.target.checked, port: e.target.checked ? 993 : 143 })} />
          <div><Button variant="ghost" onClick={() => setForm(null)}>{t("common.cancel")}</Button></div>
        </Section>
      )}
      <Dialog open={!!deleting} onClose={() => { setDeleting(null); setConfirmText(""); }} title={t("mailbox.deleteTitle")}
        footer={<><Button onClick={() => setDeleting(null)}>{t("common.cancel")}</Button><Button variant="danger" disabled={confirmText !== deleting?.name} onClick={() => deleting && del.mutate(deleting.id)}>{t("common.delete")}</Button></>}>
        <p className="mb-3 text-base text-fg-2">{t("mailbox.deleteText")}</p>
        <Field label={t("common.typeToConfirm", { text: deleting?.name })}>{(p) => <Input {...p} value={confirmText} onChange={(e) => setConfirmText(e.target.value)} />}</Field>
      </Dialog>
    </div>
  );
}

/** TOTP setup: start (secret), confirm with a code (recovery codes shown once), disable with password and code. */
function TwoFactor() {
  const { t } = useTranslation();
  const { me } = useSession();
  const qc = useQueryClient();
  const toast = useToast();
  const [setup, setSetup] = useState<{ secret: string; uri: string } | null>(null);
  const [code, setCode] = useState("");
  const [recovery, setRecovery] = useState<string[] | null>(null);
  const [disabling, setDisabling] = useState(false);
  const [pw, setPw] = useState("");
  const refresh = () => qc.invalidateQueries({ queryKey: ["me"] });
  const start = useMutation({ mutationFn: () => api.post<{ secret: string; uri: string }>("/api/v1/me/2fa/start"), onSuccess: setSetup });
  const enable = useMutation({
    mutationFn: () => api.post<{ recoveryCodes: string[] }>("/api/v1/me/2fa/enable", { code }),
    onSuccess: (r) => { setRecovery(r.recoveryCodes); setSetup(null); setCode(""); refresh(); },
  });
  const disable = useMutation({
    mutationFn: () => api.post("/api/v1/me/2fa/disable", { password: pw, code }),
    onSuccess: () => { setDisabling(false); setPw(""); setCode(""); refresh(); toast("ok", t("twoFactor.disabled")); },
  });
  return (
    <Card title={t("twoFactor.title")} actions={<StatusChip status={me.twoFactor ? "ok" : "unknown"} label={me.twoFactor ? t("twoFactor.on") : t("twoFactor.off")} />}>
      <p className="mb-4 text-base text-fg-2">{t("twoFactor.description")}</p>
      {recovery && (
        <Alert tone="warn" title={t("twoFactor.recoveryTitle")}>
          <p className="mb-2">{t("twoFactor.recoveryText")}</p>
          <ul className="grid grid-cols-2 gap-1 sm:grid-cols-4">{recovery.map((c) => <li key={c}><Mono>{c}</Mono></li>)}</ul>
          <div className="mt-3 flex gap-2">
            <Button size="sm" onClick={() => { navigator.clipboard?.writeText(recovery.join("\n")); toast("ok", t("common.copied")); }}><Copy aria-hidden size={14} />{t("common.copy")}</Button>
            <Button size="sm" variant="primary" onClick={() => setRecovery(null)}>{t("twoFactor.saved")}</Button>
          </div>
        </Alert>
      )}
      {!me.twoFactor && !setup && !recovery && (
        <>
          {start.error && <div className="mb-3"><Alert tone="bad">{errorText(t, start.error)}</Alert></div>}
          <Button variant="primary" onClick={() => start.mutate()} disabled={start.isPending}>{t("twoFactor.setup")}</Button>
        </>
      )}
      {setup && (
        <form className="flex flex-col gap-4" onSubmit={(e) => { e.preventDefault(); enable.mutate(); }}>
          <ol className="list-decimal pl-5 text-base text-fg-2">
            <li>{t("twoFactor.step1")}</li>
            <li>{t("twoFactor.step2")}</li>
          </ol>
          <div className="flex flex-wrap items-center gap-2">
            <Mono className="rounded-ctl border border-line bg-subtle px-2 py-1 break-all">{setup.secret}</Mono>
            <Button size="sm" onClick={() => { navigator.clipboard?.writeText(setup.secret); toast("ok", t("common.copied")); }}><Copy aria-hidden size={14} />{t("common.copy")}</Button>
            <a href={setup.uri} className="text-sm text-accent hover:underline">{t("twoFactor.openApp")}</a>
          </div>
          <Field label={t("twoFactor.code")} className="max-w-xs">{(p) => <Input {...p} inputMode="numeric" autoComplete="one-time-code" maxLength={7} required value={code} onChange={(e) => setCode(e.target.value)} />}</Field>
          {enable.error && <Alert tone="bad">{errorText(t, enable.error)}</Alert>}
          <div className="flex gap-2"><Button type="submit" variant="primary" disabled={enable.isPending}>{t("twoFactor.confirm")}</Button><Button onClick={() => { setSetup(null); setCode(""); }}>{t("common.cancel")}</Button></div>
        </form>
      )}
      {me.twoFactor && !recovery && (
        <Button variant="danger" onClick={() => setDisabling(true)}>{t("twoFactor.disable")}</Button>
      )}
      <Dialog open={disabling} onClose={() => setDisabling(false)} title={t("twoFactor.disableTitle")}
        footer={<><Button onClick={() => setDisabling(false)}>{t("common.cancel")}</Button><Button variant="danger" disabled={!pw || !code || disable.isPending} onClick={() => disable.mutate()}>{t("twoFactor.disable")}</Button></>}>
        <div className="flex flex-col gap-3">
          <p className="text-base text-fg-2">{t("twoFactor.disableText")}</p>
          <Field label={t("profile.currentPassword")}>{(p) => <Input {...p} type="password" autoComplete="current-password" value={pw} onChange={(e) => setPw(e.target.value)} />}</Field>
          <Field label={t("auth.code")} hint={t("auth.codeHint")}>{(p) => <Input {...p} autoComplete="one-time-code" value={code} onChange={(e) => setCode(e.target.value)} />}</Field>
          {disable.error && <Alert tone="bad">{errorText(t, disable.error)}</Alert>}
        </div>
      </Dialog>
    </Card>
  );
}

interface Limit { used: number; max: number | "" }

/** Edition and usage against its limits. Limits only stop creating new items; existing data stays readable and exportable. */
function PlanSettings() {
  const { t } = useTranslation();
  const { base, me } = useSession();
  const q = useQuery({ queryKey: ["edition", base], queryFn: () => api.get<{ name: string; limits: Record<string, Limit> }>(`${base}/edition`) });
  if (q.isPending) return <Loading rows={4} />;
  if (q.error) return <ErrorState error={q.error} retry={q.refetch} />;
  const rows = Object.entries(q.data.limits);
  return (
    <div className="flex flex-col gap-4">
    <Card title={t("plan.title")} actions={<StatusChip status="ok" label={t(`plan.names.${q.data.name}`, { defaultValue: q.data.name })} />}>
      <p className="mb-4 text-base text-fg-2">{t("plan.description")}</p>
      <ul className="flex flex-col gap-4">
        {rows.map(([key, l]) => {
          const unlimited = l.max === "";
          const full = !unlimited && l.used >= (l.max as number);
          return (
            <li key={key}>
              <div className="mb-1 flex items-baseline justify-between text-base">
                <span>{t(`plan.limits.${key}`)}</span>
                <span className="tabular text-fg-2">{unlimited ? t("plan.unlimited", { used: l.used }) : `${l.used} / ${l.max}`}</span>
              </div>
              {!unlimited && (
                <div role="progressbar" aria-label={t(`plan.limits.${key}`)} aria-valuemin={0} aria-valuemax={l.max as number} aria-valuenow={Math.min(l.used, l.max as number)} className="h-1.5 overflow-hidden rounded-full bg-subtle">
                  <div className={cx("h-full rounded-full", full ? "bg-warn" : "bg-accent")} style={{ width: `${Math.min(100, (l.used / (l.max as number)) * 100)}%` }} />
                </div>
              )}
              {full && <p className="mt-1 text-xs text-warn">{t("plan.reached")}</p>}
            </li>
          );
        })}
      </ul>
      <p className="mt-5 text-sm text-fg-2">{t("plan.never")}</p>
    </Card>
    {me.edition === "community" && me.upgradeUrl && (
      <Card title={t("upgrade.title")}>
        <ul className="mb-4 list-disc pl-5 text-base text-fg-2">
          <li>{t("upgrade.noLimits")}</li><li>{t("upgrade.hosting")}</li><li>{t("upgrade.support")}</li>
        </ul>
        <a href={me.upgradeUrl} target="_blank" rel="noopener noreferrer"><Button variant="primary">{t("upgrade.cta")}</Button></a>
      </Card>
    )}
    </div>
  );
}
