import { useQueryClient } from "@tanstack/react-query";
import { Link, useNavigate, useRouterState } from "@tanstack/react-router";
import {
  Archive, ArrowDownToLine, ArrowUpFromLine, LayoutDashboard, LogOut, Menu, PanelLeftClose, PanelLeftOpen, ScrollText, Server, Settings, ShieldCheck, X,
} from "lucide-react";
import { useEffect, useState, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { api, type Permission } from "../api";
import { useSession } from "../session";
import { Select, cx } from "./ui";

type Item = { to: string; key: string; icon: typeof Archive; perm?: Permission; operator?: boolean };
const groups: { key?: string; items: Item[] }[] = [
  { items: [{ to: "/", key: "nav.overview", icon: LayoutDashboard }] },
  { key: "nav.invoices", items: [
    { to: "/ausgang", key: "nav.outgoing", icon: ArrowUpFromLine },
    { to: "/eingang", key: "nav.incoming", icon: ArrowDownToLine },
    { to: "/pruefen", key: "nav.validate", icon: ShieldCheck },
  ] },
  { items: [
    { to: "/archiv", key: "nav.archive", icon: Archive },
    { to: "/auditlog", key: "nav.audit", icon: ScrollText, perm: "audit.read" },
    { to: "/einstellungen", key: "nav.settings", icon: Settings },
    { to: "/admin", key: "nav.admin", icon: Server, operator: true },
  ] },
];

export function Wordmark({ compact }: { compact?: boolean }) {
  return (
    <span className="inline-flex items-center gap-2">
      <img src="/mark.svg" alt="" width={22} height={22} />
      {!compact && <span className="text-md font-semibold tracking-tight text-fg">Belegwerk</span>}
    </span>
  );
}

export function Shell({ children, sourceUrl }: { children: ReactNode; sourceUrl?: string | null }) {
  const { t, i18n } = useTranslation();
  const { me, org, setOrg, can } = useSession();
  const [collapsed, setCollapsed] = useState(() => localStorage.getItem("bw.nav") === "rail");
  const [drawer, setDrawer] = useState(false);
  const path = useRouterState({ select: (s) => s.location.pathname });
  const nav = useNavigate();
  const qc = useQueryClient();
  useEffect(() => setDrawer(false), [path]);
  useEffect(() => localStorage.setItem("bw.nav", collapsed ? "rail" : "full"), [collapsed]);

  const active = (to: string) => (to === "/" ? path === "/" : path.startsWith(to));
  const current = groups.flatMap((g) => g.items).filter((i) => active(i.to)).pop();

  const logout = async () => {
    await api.post("/api/v1/auth/logout");
    qc.clear();
    nav({ to: "/login" });
  };
  const switchLanguage = async () => {
    const next = i18n.language === "de" ? "en" : "de";
    await i18n.changeLanguage(next);
    await api.patch("/api/v1/me", { language: next });
    qc.invalidateQueries({ queryKey: ["me"] });
  };

  const sidebar = (rail: boolean) => (
    <nav aria-label={t("nav.main")} className="flex h-full flex-col">
      <div className={cx("flex h-14 items-center border-b border-line", rail ? "justify-center" : "px-4")}>
        <Link to="/" aria-label="Belegwerk"><Wordmark compact={rail} /></Link>
        {!rail && (
          <span title={t("beta.title")} className="ml-2 rounded-full border border-accent px-2 py-0.5 text-xs font-medium text-accent">
            {t("beta.badge")}
          </span>
        )}
      </div>
      <div className="flex-1 overflow-y-auto px-2 py-3">
        {groups.map((g, gi) => (
          <div key={gi} className="mb-3">
            {g.key && !rail && <p className="px-2.5 pb-1 text-xs font-medium text-fg-3">{t(g.key)}</p>}
            <ul className="flex flex-col gap-0.5">
              {g.items.filter((i) => (!i.perm || can(i.perm)) && (!i.operator || me.operator)).map((i) => (
                <li key={i.to}>
                  <Link to={i.to} title={rail ? t(i.key) : undefined} aria-current={active(i.to) ? "page" : undefined}
                    className={cx("flex h-8 items-center gap-2.5 rounded-ctl text-base", rail ? "justify-center" : "px-2.5",
                      active(i.to) ? "bg-accent-subtle font-medium text-accent" : "text-fg-2 hover:bg-subtle hover:text-fg")}>
                    <i.icon aria-hidden size={16} />
                    {!rail && t(i.key)}
                    {rail && <span className="sr-only">{t(i.key)}</span>}
                  </Link>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </div>
      {!rail && (
        <div className="border-t border-line px-4 py-3 text-xs text-fg-3">
          {me.edition === "community" && me.upgradeUrl && (
            <p className="mb-2 text-fg-2">
              {t("upgrade.line")}{" "}
              <a href={me.upgradeUrl} target="_blank" rel="noopener noreferrer" className="font-medium text-accent hover:underline">{t("upgrade.cta")}</a>
            </p>
          )}
          <p>Belegwerk by Pixelcity · 0.1.0</p>
          <p className="mt-0.5">
            {sourceUrl ? <a className="underline hover:text-fg" href={sourceUrl}>{t("nav.source")}</a> : t("nav.license")}
          </p>
        </div>
      )}
    </nav>
  );

  return (
    <div className="min-h-screen">
      <a href="#main" className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-50 focus:rounded-ctl focus:bg-surface focus:px-3 focus:py-2">{t("nav.skip")}</a>
      <aside className={cx("fixed inset-y-0 left-0 z-30 hidden border-r border-line bg-surface lg:block", collapsed ? "w-16" : "w-60")}>
        {sidebar(collapsed)}
      </aside>
      {drawer && (
        <div className="fixed inset-0 z-40 lg:hidden">
          <button aria-label={t("nav.close")} className="absolute inset-0 bg-fg/30" onClick={() => setDrawer(false)} />
          <aside className="absolute inset-y-0 left-0 w-64 border-r border-line bg-surface shadow-raised">
            <button aria-label={t("nav.close")} onClick={() => setDrawer(false)} className="absolute top-3.5 right-3 rounded-ctl p-1 text-fg-2 hover:bg-subtle"><X size={18} /></button>
            {sidebar(false)}
          </aside>
        </div>
      )}
      <div className={cx(collapsed ? "lg:pl-16" : "lg:pl-60")}>
        <header className="sticky top-0 z-20 flex h-14 items-center gap-3 border-b border-line bg-surface px-4 lg:px-6">
          <button aria-label={t("nav.open")} onClick={() => setDrawer(true)} className="rounded-ctl p-1.5 text-fg-2 hover:bg-subtle lg:hidden"><Menu size={18} /></button>
          <button aria-label={collapsed ? t("nav.expand") : t("nav.collapse")} onClick={() => setCollapsed(!collapsed)} className="hidden rounded-ctl p-1.5 text-fg-2 hover:bg-subtle lg:block">
            {collapsed ? <PanelLeftOpen size={18} /> : <PanelLeftClose size={18} />}
          </button>
          <nav aria-label={t("nav.breadcrumbs")} className="min-w-0 flex-1 truncate text-base text-fg-2">
            <span className={current && current.to !== "/" ? "hidden sm:inline" : ""}>{org.name}</span>
            {current && current.to !== "/" && <><span className="mx-1.5 hidden text-fg-3 sm:inline">/</span><span className="text-fg">{t(current.key)}</span></>}
          </nav>
          {me.orgs.length > 1 && (
            <Select aria-label={t("nav.organisation")} value={org.id} onChange={(e) => setOrg(e.target.value)} className="hidden w-48 sm:block">
              {me.orgs.map((o) => <option key={o.id} value={o.id}>{o.name}</option>)}
            </Select>
          )}
          <button onClick={switchLanguage} className="h-8 rounded-ctl px-2 text-sm font-medium text-fg-2 hover:bg-subtle" aria-label={t("nav.language")}>
            {i18n.language === "de" ? "EN" : "DE"}
          </button>
          <Link to="/einstellungen" className="hidden max-w-40 truncate text-sm text-fg-2 hover:text-fg sm:block">{me.name}</Link>
          <button onClick={logout} className="inline-flex h-8 items-center gap-1.5 rounded-ctl px-2 text-sm text-fg-2 hover:bg-subtle hover:text-fg">
            <LogOut aria-hidden size={15} /><span className="hidden sm:inline">{t("nav.logout")}</span><span className="sr-only sm:hidden">{t("nav.logout")}</span>
          </button>
        </header>
        <main id="main" className="mx-auto max-w-[1200px] px-4 py-6 lg:px-8">{children}</main>
      </div>
    </div>
  );
}
