import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ShieldCheck } from "lucide-react";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { api } from "../api";
import {
  Alert, Button, Card, Check, Dialog, ErrorState, Field, Input, KeyValue, Loading, PageHeader, Select, StatusChip, Table, errorText, td, th, useToast,
} from "../components/ui";
import { bytes, dateTime, num } from "../format";
import { useSession } from "../session";
import { Section } from "./Settings";

interface Overview { users: number; orgs: number; documents: number; bytes: number; failingChecks: number; lockedUsers: number; version: string; edition: string; validator: string; masterKeySet: boolean; https: boolean; publicValidator: boolean; upgradeUrlSet: boolean }
interface AdminUser { id: string; name: string; email: string; isOperator: boolean; totpEnabled: boolean; lockedUntil: string | null; failedLogins: number; createdAt: string; orgs: number }
interface AdminOrg { id: string; name: string; members: number; invoicesThisMonth: number; mailboxes: number; files: number; bytes: number; lastCheckOk: boolean | null; lastCheckAt: string | null }

/** Instance administration for operators: health, users (unlock, reset 2FA), organisations (usage, integrity). */
export function AdminPage() {
  const { t } = useTranslation();
  const { me } = useSession();
  const qc = useQueryClient();
  const toast = useToast();
  const [reset, setReset] = useState<AdminUser | null>(null);
  const refresh = () => qc.invalidateQueries({ queryKey: ["admin"] });
  const enabled = me.operator;
  const ov = useQuery({ queryKey: ["admin", "overview"], enabled, queryFn: () => api.get<Overview>("/api/v1/admin/overview") });
  const users = useQuery({ queryKey: ["admin", "users"], enabled, queryFn: () => api.get<AdminUser[]>("/api/v1/admin/users") });
  const orgs = useQuery({ queryKey: ["admin", "orgs"], enabled, queryFn: () => api.get<AdminOrg[]>("/api/v1/admin/orgs") });
  const unlock = useMutation({ mutationFn: (id: string) => api.post(`/api/v1/admin/users/${id}/unlock`), onSuccess: () => { refresh(); toast("ok", t("admin.unlocked")); } });
  const doReset = useMutation({ mutationFn: (id: string) => api.post(`/api/v1/admin/users/${id}/reset-2fa`), onSuccess: () => { setReset(null); refresh(); toast("ok", t("admin.resetDone")); } });
  const verify = useMutation({ mutationFn: (id: string) => api.post<{ ok: boolean }>(`/api/v1/admin/orgs/${id}/verify`), onSuccess: (r) => { refresh(); toast(r.ok ? "ok" : "bad", r.ok ? t("admin.verifyOk") : t("admin.verifyFailed")); } });

  if (!enabled) return <Alert tone="warn">{t("errors.forbidden")}</Alert>;
  const o = ov.data;
  const lang = (k: string, ok: boolean) => <StatusChip key={k} status={ok ? "ok" : "warning"} label={ok ? t("admin.yes") : t("admin.no")} />;
  return (
    <>
      <PageHeader title={t("admin.title")} description={t("admin.description")} />
      <div className="flex flex-col gap-4">
        {(unlock.error || doReset.error || verify.error) && <Alert tone="bad">{errorText(t, unlock.error ?? doReset.error ?? verify.error)}</Alert>}
        {o && (o.failingChecks > 0) && <Alert tone="bad" title={t("admin.failingTitle")}>{t("admin.failingText", { count: o.failingChecks })}</Alert>}
        <Card title={t("admin.instance")}>
          {ov.error ? <ErrorState error={ov.error} retry={ov.refetch} /> : !o ? <Loading rows={4} /> : (
            <div className="grid grid-cols-1 gap-x-8 gap-y-2 lg:grid-cols-2">
              <KeyValue items={[
                [t("admin.version"), `${o.version} (${t(`plan.names.${o.edition}`, { defaultValue: o.edition })})`],
                [t("admin.validator"), o.validator],
                [t("admin.https"), lang("https", o.https)],
                [t("admin.masterKey"), lang("mk", o.masterKeySet)],
              ]} />
              <KeyValue items={[
                [t("admin.users"), `${num(o.users)} (${t("admin.lockedCount", { count: o.lockedUsers })})`],
                [t("admin.orgs"), num(o.orgs)],
                [t("admin.files"), `${num(o.documents)} · ${bytes(o.bytes)}`],
                [t("admin.publicValidator"), lang("pv", o.publicValidator)],
              ]} />
            </div>
          )}
        </Card>

        <MailSettings />

        <Card title={t("admin.orgsTitle")} bodyClass="p-0">
          {orgs.error ? <div className="p-4"><ErrorState error={orgs.error} retry={orgs.refetch} /></div> : !orgs.data ? <div className="p-4"><Loading /></div> : (
            <Table label={t("admin.orgsTitle")}>
              <thead><tr>
                <th className={th}>{t("admin.org")}</th><th className={`${th} text-right`}>{t("admin.members")}</th><th className={`${th} text-right`}>{t("admin.invoicesMonth")}</th>
                <th className={`${th} text-right`}>{t("admin.mailboxes")}</th><th className={`${th} text-right`}>{t("admin.storage")}</th><th className={th}>{t("admin.lastCheck")}</th><th className={th}><span className="sr-only">{t("common.actions")}</span></th>
              </tr></thead>
              <tbody>{orgs.data.map((g) => (
                <tr key={g.id}>
                  <td className={`${td} font-medium`}>{g.name}</td>
                  <td className={`${td} text-right`}>{g.members}</td><td className={`${td} text-right`}>{g.invoicesThisMonth}</td><td className={`${td} text-right`}>{g.mailboxes}</td>
                  <td className={`${td} text-right whitespace-nowrap`}>{g.files} · {bytes(g.bytes)}</td>
                  <td className={td}>{g.lastCheckOk === null ? <StatusChip status="unknown" label={t("dashboard.notChecked")} /> : <span className="inline-flex items-center gap-2"><StatusChip status={g.lastCheckOk ? "ok" : "failed"} label={g.lastCheckOk ? t("archive.intact") : t("archive.tampered")} /><span className="text-xs text-fg-3">{dateTime(g.lastCheckAt)}</span></span>}</td>
                  <td className={`${td} text-right`}><Button size="sm" onClick={() => verify.mutate(g.id)} disabled={verify.isPending}><ShieldCheck aria-hidden size={14} />{t("archive.verify")}</Button></td>
                </tr>))}</tbody>
            </Table>
          )}
        </Card>

        <Card title={t("admin.usersTitle")} bodyClass="p-0">
          {users.error ? <div className="p-4"><ErrorState error={users.error} retry={users.refetch} /></div> : !users.data ? <div className="p-4"><Loading /></div> : (
            <Table label={t("admin.usersTitle")}>
              <thead><tr>
                <th className={th}>{t("auth.name")}</th><th className={th}>{t("auth.email")}</th><th className={`${th} text-right`}>{t("admin.orgs")}</th>
                <th className={th}>{t("twoFactor.title")}</th><th className={th}>{t("common.status")}</th><th className={th}>{t("admin.created")}</th><th className={th}><span className="sr-only">{t("common.actions")}</span></th>
              </tr></thead>
              <tbody>{users.data.map((u) => {
                const locked = !!u.lockedUntil && new Date(u.lockedUntil) > new Date();
                return (
                  <tr key={u.id}>
                    <td className={td}>{u.name}{u.isOperator && <span className="ml-1.5 text-xs text-fg-3">{t("admin.operator")}</span>}</td>
                    <td className={`${td} text-fg-2`}>{u.email}</td>
                    <td className={`${td} text-right`}>{u.orgs}</td>
                    <td className={td}><StatusChip status={u.totpEnabled ? "ok" : "unknown"} label={u.totpEnabled ? t("twoFactor.on") : t("twoFactor.off")} /></td>
                    <td className={td}>{locked ? <StatusChip status="failed" label={t("admin.locked")} /> : <StatusChip status="ok" label={t("admin.active")} />}</td>
                    <td className={`${td} whitespace-nowrap text-fg-2`}>{dateTime(u.createdAt)}</td>
                    <td className={`${td} text-right whitespace-nowrap`}>
                      {(locked || u.failedLogins > 0) && <Button size="sm" variant="ghost" onClick={() => unlock.mutate(u.id)}>{t("admin.unlock")}<span className="sr-only"> {u.name}</span></Button>}
                      {u.totpEnabled && <Button size="sm" variant="ghost" onClick={() => setReset(u)}>{t("admin.reset2fa")}<span className="sr-only"> {u.name}</span></Button>}
                    </td>
                  </tr>);
              })}</tbody>
            </Table>
          )}
        </Card>
        <p className="text-xs text-fg-3">{t("admin.note")}</p>
      </div>
      <Dialog open={!!reset} onClose={() => setReset(null)} title={t("admin.resetTitle")}
        footer={<><Button onClick={() => setReset(null)}>{t("common.cancel")}</Button><Button variant="danger" onClick={() => reset && doReset.mutate(reset.id)}>{t("admin.reset2fa")}</Button></>}>
        <p className="text-base text-fg-2">{t("admin.resetText", { name: reset?.name })}</p>
      </Dialog>
    </>
  );
}

interface SmtpSettings {
  enabled: boolean; host: string | null; port: number; encryption: "none" | "starttls" | "tls";
  username: string | null; passwordSet: boolean; fromEmail: string | null; fromName: string | null;
  lastTestAt: string | null; lastTestOk: boolean | null; lastTestError: string | null;
}
type SmtpForm = { enabled: boolean; host: string; port: number; encryption: string; username: string; password: string; fromEmail: string; fromName: string };
const formOf = (d: SmtpSettings): SmtpForm => ({
  enabled: d.enabled, host: d.host ?? "", port: d.port, encryption: d.encryption, username: d.username ?? "",
  password: "", fromEmail: d.fromEmail ?? "", fromName: d.fromName ?? "",
});

/**
 * The single, instance-wide outgoing mail server, so Belegwerk can email invoices to customers
 * directly. A singleton: one form, no list. "Test" tries the server with whatever is currently
 * typed, saved or not, so a new password or host can be checked before it is committed.
 */
function MailSettings() {
  const { t } = useTranslation();
  const qc = useQueryClient();
  const toast = useToast();
  const q = useQuery({ queryKey: ["admin", "mail"], queryFn: () => api.get<SmtpSettings>("/api/v1/admin/mail") });
  const [form, setForm] = useState<SmtpForm | null>(null);
  const [dirty, setDirty] = useState(false);
  useEffect(() => {
    if (q.data && !dirty) setForm(formOf(q.data));
  }, [q.data]); // eslint-disable-line react-hooks/exhaustive-deps
  const set = (patch: Partial<SmtpForm>) => { setForm((f) => (f ? { ...f, ...patch } : f)); setDirty(true); };
  const refresh = () => qc.invalidateQueries({ queryKey: ["admin", "mail"] });
  const save = useMutation({
    mutationFn: () => api.put("/api/v1/admin/mail", { ...form, password: form!.password || undefined }),
    onSuccess: () => { setDirty(false); refresh(); toast("ok", t("settings.saved")); },
  });
  const test = useMutation({
    mutationFn: () => api.post<{ ok: boolean; error: string }>("/api/v1/admin/mail/test", { ...form, password: form?.password || undefined }),
    onSuccess: (r) => { refresh(); toast(r.ok ? "ok" : "bad", r.ok ? t("smtp.testOk") : t("smtp.testFailed", { error: r.error })); },
  });

  if (q.error) return <Card title={t("smtp.title")}><ErrorState error={q.error} retry={q.refetch} /></Card>;
  if (!q.data || !form) return <Card title={t("smtp.title")}><Loading rows={4} /></Card>;
  const d = q.data;
  return (
    <Section title={t("smtp.title")} description={t("smtp.description")} onSubmit={(e) => { e.preventDefault(); save.mutate(); }}
      saving={save.isPending} dirty={dirty} error={save.error}>
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        <Field label={t("smtp.host")} className="sm:col-span-2">{(p) => <Input {...p} placeholder="smtp.example.com" value={form.host} onChange={(e) => set({ host: e.target.value })} />}</Field>
        <Field label={t("mailbox.port")}>{(p) => <Input {...p} type="number" value={form.port} onChange={(e) => set({ port: Number(e.target.value) })} />}</Field>
        <Field label={t("smtp.encryption")}>{(p) => (
          <Select {...p} value={form.encryption} onChange={(e) => set({ encryption: e.target.value })}>
            <option value="none">{t("smtp.encryptionNone")}</option>
            <option value="starttls">{t("smtp.encryptionStarttls")}</option>
            <option value="tls">{t("smtp.encryptionTls")}</option>
          </Select>)}</Field>
        <Field label={t("mailbox.username")} hint={t("smtp.usernameHint")}>{(p) => <Input {...p} autoComplete="off" value={form.username} onChange={(e) => set({ username: e.target.value })} />}</Field>
        <Field label={t("mailbox.password")} hint={d.passwordSet ? t("smtp.passwordSetHint") : t("mailbox.passwordHint")}>
          {(p) => <Input {...p} type="password" autoComplete="new-password" value={form.password} onChange={(e) => set({ password: e.target.value })} />}</Field>
        <Field label={t("smtp.fromEmail")} hint={t("smtp.fromEmailHint")} className="sm:col-span-2">
          {(p) => <Input {...p} type="email" placeholder="rechnung@ihre-firma.de" value={form.fromEmail} onChange={(e) => set({ fromEmail: e.target.value })} />}</Field>
        <Field label={t("smtp.fromName")} className="sm:col-span-2">{(p) => <Input {...p} value={form.fromName} onChange={(e) => set({ fromName: e.target.value })} />}</Field>
      </div>
      <Check label={t("smtp.enabled")} hint={t("smtp.enabledHint")} checked={form.enabled} onChange={(e) => set({ enabled: e.target.checked })} />
      <div className="flex flex-wrap items-center justify-between gap-3 border-t border-line pt-4">
        <p className="text-xs text-fg-3">
          {d.lastTestAt
            ? <>{t("smtp.lastTest", { date: dateTime(d.lastTestAt) })} <StatusChip status={d.lastTestOk ? "ok" : "failed"} label={d.lastTestOk ? t("mailbox.testOk") : t("status.failed")} />{!d.lastTestOk && d.lastTestError ? ` ${d.lastTestError}` : ""}</>
            : t("smtp.neverTested")}
        </p>
        <Button onClick={() => test.mutate()} disabled={test.isPending}>{test.isPending ? t("smtp.testing") : t("smtp.test")}</Button>
      </div>
      {test.error && <Alert tone="bad">{errorText(t, test.error)}</Alert>}
    </Section>
  );
}
