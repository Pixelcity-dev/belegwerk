import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useNavigate, useParams, useSearch } from "@tanstack/react-router";
import { useState, type FormEvent, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { ApiError, api, type InvoiceData, type Me, type Report, type Totals } from "../api";
import { Wordmark } from "../components/Shell";
import { Alert, Button, Card, ErrorState, Field, Input, Loading, errorText } from "../components/ui";
import { money } from "../format";
import { CompanyFields, useCompanyForm } from "./Settings";
import { ReportView } from "./Validate";

export function PublicLayout({ children, wide }: { children: ReactNode; wide?: boolean }) {
  const { t, i18n } = useTranslation();
  return (
    <div className="flex min-h-screen flex-col">
      <header className="flex h-14 items-center justify-between border-b border-line bg-surface px-4 lg:px-6">
        <Link to="/" aria-label="Belegwerk"><Wordmark /></Link>
        <button className="h-8 rounded-ctl px-2 text-sm font-medium text-fg-2 hover:bg-subtle" aria-label={t("nav.language")}
          onClick={() => i18n.changeLanguage(i18n.language === "de" ? "en" : "de")}>{i18n.language === "de" ? "EN" : "DE"}</button>
      </header>
      <main id="main" className={`mx-auto w-full flex-1 px-4 py-10 ${wide ? "max-w-[960px]" : "max-w-[440px]"}`}>{children}</main>
      <footer className="px-4 py-4 text-center text-xs text-fg-3">Belegwerk by Pixelcity · {t("nav.license")}</footer>
    </div>
  );
}

export function LoginPage() {
  const { t } = useTranslation();
  const nav = useNavigate();
  const qc = useQueryClient();
  const search = useSearch({ strict: false }) as { next?: string };
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [code, setCode] = useState("");
  const [needCode, setNeedCode] = useState(false);
  const login = useMutation({
    mutationFn: () => api.post<Me>("/api/v1/auth/login", { email, password, code: needCode ? code : undefined }),
    onError: (e) => { if (e instanceof ApiError && e.code === "totp_required") setNeedCode(true); },
    onSuccess: (me) => {
      qc.setQueryData(["me"], me);
      nav({ to: search.next && search.next.startsWith("/") && !search.next.startsWith("//") ? search.next : "/" });
    },
  });
  const submit = (e: FormEvent) => { e.preventDefault(); login.mutate(); };
  return (
    <PublicLayout>
      <h1 className="mb-1 text-lg font-semibold tracking-tight">{t("auth.loginTitle")}</h1>
      <p className="mb-6 text-base text-fg-2">{t("auth.loginText")}</p>
      <Card>
        <form onSubmit={submit} className="flex flex-col gap-4">
          <Field label={t("auth.email")}>{(p) => <Input {...p} type="email" autoComplete="username" required value={email} onChange={(e) => setEmail(e.target.value)} />}</Field>
          <Field label={t("auth.password")}>{(p) => <Input {...p} type="password" autoComplete="current-password" required value={password} onChange={(e) => setPassword(e.target.value)} />}</Field>
          {needCode && (
            <Field label={t("auth.code")} hint={t("auth.codeHint")}>
              {(p) => <Input {...p} autoFocus inputMode="text" autoComplete="one-time-code" required value={code} onChange={(e) => setCode(e.target.value)} />}
            </Field>
          )}
          {login.error && !(login.error instanceof ApiError && login.error.code === "totp_required") && <Alert tone="bad">{errorText(t, login.error)}</Alert>}
          {needCode && !login.error && <Alert>{t("auth.codeNeeded")}</Alert>}
          <Button type="submit" variant="primary" disabled={login.isPending}>{t("auth.login")}</Button>
        </form>
      </Card>
      <p className="mt-6 text-center text-base text-fg-2"><Link to="/pruefen" className="text-accent hover:underline">{t("auth.toPublicValidator")}</Link></p>
    </PublicLayout>
  );
}

/** First run: owner account and organisation, company data, then a live validation of a sample invoice. */
export function SetupPage() {
  const { t, i18n } = useTranslation();
  const qc = useQueryClient();
  const nav = useNavigate();
  const [step, setStep] = useState(1); // 1 language, 2 account, 3 company, 4 check
  const [org, setOrg] = useState<string | null>(null);
  const [form, setForm] = useState({ name: "", email: "", password: "", organisation: "" });
  const create = useMutation({
    mutationFn: () => api.post<{ org: string }>("/api/v1/setup", { ...form, language: i18n.language }),
    onSuccess: (r) => {
      setOrg(r.org);
      localStorage.setItem("bw.org", r.org);
      qc.invalidateQueries({ queryKey: ["setup"] });
      qc.invalidateQueries({ queryKey: ["me"] });
      setStep(3);
    },
  });
  const steps = [t("setup.stepLanguage"), t("setup.step1"), t("setup.step2"), t("setup.step3")];
  return (
    <PublicLayout wide={step > 2}>
      <h1 className="text-lg font-semibold tracking-tight">{t("setup.title")}</h1>
      <ol className="my-6 flex flex-wrap gap-x-6 gap-y-2 text-sm" aria-label={t("setup.progress")}>
        {steps.map((s, i) => (
          <li key={s} aria-current={step === i + 1 ? "step" : undefined} className={step === i + 1 ? "font-medium text-accent" : step > i + 1 ? "text-fg" : "text-fg-3"}>
            <span className="tabular mr-1.5">{i + 1}.</span>{s}
          </li>
        ))}
      </ol>
      <div role="progressbar" aria-label={t("setup.progress")} aria-valuemin={1} aria-valuemax={steps.length} aria-valuenow={step} className="-mt-3 mb-6 h-1 overflow-hidden rounded-full bg-subtle">
        <div className="progress-fill h-full rounded-full bg-accent" style={{ width: `${(step / steps.length) * 100}%` }} />
      </div>
      <div key={step} className="step-enter">
      {step === 1 && (
        <Card title={t("setup.languageTitle")}>
          <p className="mb-4 text-base text-fg-2">{t("setup.languageText")}</p>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            {(["de", "en"] as const).map((l) => (
              <button key={l} type="button" lang={l} aria-pressed={i18n.language === l} onClick={() => i18n.changeLanguage(l)}
                className={`rounded-card border px-4 py-4 text-left transition-colors ${i18n.language === l ? "border-accent bg-accent-subtle" : "border-line-strong bg-surface hover:bg-subtle"}`}>
                <span className="block text-md font-semibold">{l === "de" ? "Deutsch" : "English"}</span>
                <span className="block text-sm text-fg-2">{l === "de" ? "Oberfläche und Berichte auf Deutsch" : "Interface and reports in English"}</span>
              </button>
            ))}
          </div>
          <div className="mt-5 flex justify-end"><Button variant="primary" onClick={() => setStep(2)}>{t("setup.continue")}</Button></div>
        </Card>
      )}
      {step === 2 && (
        <Card>
          <form className="flex flex-col gap-4" onSubmit={(e) => { e.preventDefault(); create.mutate(); }}>
            <p className="text-base text-fg-2">{t("setup.intro")}</p>
            <Field label={t("setup.orgName")}>{(p) => <Input {...p} required value={form.organisation} onChange={(e) => setForm({ ...form, organisation: e.target.value })} />}</Field>
            <Field label={t("auth.name")}>{(p) => <Input {...p} required autoComplete="name" value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} />}</Field>
            <Field label={t("auth.email")}>{(p) => <Input {...p} type="email" required autoComplete="username" value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} />}</Field>
            <Field label={t("auth.password")} hint={t("auth.passwordRule")}>{(p) => <Input {...p} type="password" required minLength={12} autoComplete="new-password" value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} />}</Field>
            {create.error && <Alert tone="bad">{errorText(t, create.error)}</Alert>}
            <div className="flex justify-between gap-2">
              <Button onClick={() => setStep(1)}>{t("common.back")}</Button>
              <Button type="submit" variant="primary" disabled={create.isPending}>{t("setup.create")}</Button>
            </div>
          </form>
        </Card>
      )}
      {step === 3 && org && <SetupCompany org={org} onDone={() => setStep(4)} />}
      {step === 4 && org && <SetupCheck org={org} onDone={() => nav({ to: "/" })} onBack={() => setStep(3)} />}
      </div>
    </PublicLayout>
  );
}

function SetupCompany({ org, onDone }: { org: string; onDone: () => void }) {
  const { t } = useTranslation();
  const f = useCompanyForm(`/api/v1/orgs/${org}`, onDone);
  if (!f.ready) return <Loading />;
  return (
    <Card title={t("setup.companyTitle")}>
      <p className="mb-4 text-base text-fg-2">{t("setup.companyText")}</p>
      <form onSubmit={f.submit} className="flex flex-col gap-4">
        <CompanyFields f={f} />
        {f.error && <Alert tone="bad">{errorText(t, f.error)}</Alert>}
        <div className="flex justify-end"><Button type="submit" variant="primary" disabled={f.saving}>{t("setup.continue")}</Button></div>
      </form>
    </Card>
  );
}

function SetupCheck({ org, onDone, onBack }: { org: string; onDone: () => void; onBack: () => void }) {
  const { t } = useTranslation();
  const check = useQuery({
    queryKey: ["setup-check", org],
    queryFn: async () => {
      const sample = await api.get<InvoiceData>("/api/v1/sample-invoice");
      return api.post<{ totals: Totals | null; report: Report | null; missing: string[] }>(`/api/v1/orgs/${org}/invoices/preview`, { ...sample, seller: null, payment: null });
    },
  });
  if (check.isPending) return <Card><Loading /></Card>;
  if (check.error) return <ErrorState error={check.error} retry={check.refetch} />;
  const r = check.data;
  return (
    <Card title={t("setup.checkTitle")}>
      <p className="mb-4 text-base text-fg-2">{t("setup.checkText")}</p>
      {r.report?.verdict === "valid" && (
        <svg aria-hidden width="40" height="40" viewBox="0 0 40 40" fill="none" className="mb-3">
          <circle cx="20" cy="20" r="18" stroke="var(--success)" strokeWidth="2.5" className="draw" pathLength="1" />
          <path d="M12 21l6 6 11-12" stroke="var(--success)" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round" className="draw draw-delay" pathLength="1" />
        </svg>
      )}
      {r.report ? <ReportView report={r.report} /> : <Alert tone="warn" title={t("editor.incomplete")}>{r.missing.join(", ")}</Alert>}
      {r.totals && <p className="mt-3 text-base text-fg-2">{t("setup.sampleTotal", { amount: money(r.totals.gross) })}</p>}
      <div className="mt-5 flex justify-between gap-2">
        <Button onClick={onBack}>{t("common.back")}</Button>
        <Button variant="primary" onClick={onDone}>{t("setup.finish")}</Button>
      </div>
    </Card>
  );
}

export function InvitePage() {
  const { t, i18n } = useTranslation();
  const { token } = useParams({ strict: false }) as { token: string };
  const nav = useNavigate();
  const qc = useQueryClient();
  const inv = useQuery({ queryKey: ["invite", token], queryFn: () => api.get<{ email: string; role: string; organisation: string; userExists: boolean }>(`/api/v1/invitations/${token}`), retry: false });
  const [name, setName] = useState("");
  const [password, setPassword] = useState("");
  const accept = useMutation({
    mutationFn: () => api.post(`/api/v1/invitations/${token}/accept`, { name, password, language: i18n.language }),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ["me"] }); nav({ to: "/" }); },
  });
  return (
    <PublicLayout>
      <h1 className="mb-6 text-lg font-semibold tracking-tight">{t("invite.title")}</h1>
      {inv.isPending && <Loading />}
      {inv.error && <Alert tone="bad" title={t("invite.invalid")}>{t("invite.invalidText")}</Alert>}
      {inv.data && (
        <Card>
          <p className="mb-4 text-base">{t("invite.text", { org: inv.data.organisation, role: t(`roles.${inv.data.role}`) })}</p>
          <form className="flex flex-col gap-4" onSubmit={(e) => { e.preventDefault(); accept.mutate(); }}>
            <Field label={t("auth.email")}>{(p) => <Input {...p} value={inv.data.email} disabled />}</Field>
            {!inv.data.userExists && <>
              <Field label={t("auth.name")}>{(p) => <Input {...p} required value={name} onChange={(e) => setName(e.target.value)} />}</Field>
              <Field label={t("auth.password")} hint={t("auth.passwordRule")}>{(p) => <Input {...p} type="password" required minLength={12} autoComplete="new-password" value={password} onChange={(e) => setPassword(e.target.value)} />}</Field>
            </>}
            {inv.data.userExists && <Alert>{t("invite.signInFirst")}</Alert>}
            {accept.error && <Alert tone="bad">{errorText(t, accept.error)}</Alert>}
            <Button type="submit" variant="primary" disabled={accept.isPending}>{t("invite.accept")}</Button>
          </form>
        </Card>
      )}
    </PublicLayout>
  );
}
