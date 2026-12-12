import { createRootRoute, createRoute, createRouter, Navigate, Outlet } from "@tanstack/react-router";
import { lazy, Suspense, useEffect, useState, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { ApiError, useMe, useSetup } from "./api";
import { Shell } from "./components/Shell";
import { Loading } from "./components/ui";
import { SessionProvider } from "./session";

const AdminPage = lazy(() => import("./pages/Admin").then((m) => ({ default: m.AdminPage })));
const ArchivePage = lazy(() => import("./pages/Archive").then((m) => ({ default: m.ArchivePage })));
const AuditPage = lazy(() => import("./pages/Audit").then((m) => ({ default: m.AuditPage })));
const Dashboard = lazy(() => import("./pages/Dashboard").then((m) => ({ default: m.Dashboard })));
const InboxDetail = lazy(() => import("./pages/Inbox").then((m) => ({ default: m.InboxDetail })));
const InboxList = lazy(() => import("./pages/Inbox").then((m) => ({ default: m.InboxList })));
const InvitePage = lazy(() => import("./pages/Auth").then((m) => ({ default: m.InvitePage })));
const LoginPage = lazy(() => import("./pages/Auth").then((m) => ({ default: m.LoginPage })));
const SetupPage = lazy(() => import("./pages/Auth").then((m) => ({ default: m.SetupPage })));
const InvoiceEditor = lazy(() => import("./pages/Editor").then((m) => ({ default: m.InvoiceEditor })));
const OutgoingDetail = lazy(() => import("./pages/Outgoing").then((m) => ({ default: m.OutgoingDetail })));
const OutgoingList = lazy(() => import("./pages/Outgoing").then((m) => ({ default: m.OutgoingList })));
const SettingsPage = lazy(() => import("./pages/Settings").then((m) => ({ default: m.SettingsPage })));
const PublicValidate = lazy(() => import("./pages/Validate").then((m) => ({ default: m.PublicValidate })));
const ValidatePage = lazy(() => import("./pages/Validate").then((m) => ({ default: m.ValidatePage })));

/** Loads the session; redirects to setup or login when needed. */
function Authed({ children }: { children: ReactNode }) {
  const setup = useSetup();
  const me = useMe();
  const { i18n } = useTranslation();
  const [orgId, setOrgId] = useState<string | null>(() => localStorage.getItem("bw.org"));
  useEffect(() => {
    if (me.data && me.data.language !== i18n.language) i18n.changeLanguage(me.data.language);
  }, [me.data?.language]); // eslint-disable-line react-hooks/exhaustive-deps
  if (setup.data?.needed) return <Navigate to="/setup" />;
  if (me.error instanceof ApiError && me.error.status === 401) return <Navigate to="/login" search={{ next: location.pathname }} />;
  if (!me.data) return <div className="p-8"><Loading rows={4} /></div>;
  const choose = (id: string) => { localStorage.setItem("bw.org", id); setOrgId(id); };
  return (
    <SessionProvider me={me.data} orgId={orgId} setOrg={choose}>
      <Shell sourceUrl={setup.data?.sourceUrl}><Suspense fallback={<Loading rows={5} />}>{children}</Suspense></Shell>
    </SessionProvider>
  );
}

function ValidateGate() {
  const me = useMe();
  if (me.isPending) return <div className="p-8"><Loading rows={4} /></div>;
  if (me.data) return <Authed><ValidatePage /></Authed>;
  return <PublicValidate />;
}

const root = createRootRoute({
  component: () => <Suspense fallback={<div className="p-8"><Loading rows={4} /></div>}><Outlet /></Suspense>,
});
const app = createRoute({ getParentRoute: () => root, id: "app", component: () => <Authed><Outlet /></Authed> });
const page = (path: string, component: () => ReactNode) => createRoute({ getParentRoute: () => app, path, component });

export const routes = {
  outgoingDetail: page("/ausgang/$id", () => <OutgoingDetail />),
  inboxDetail: page("/eingang/$id", () => <InboxDetail />),
  editDraft: page("/ausgang/$id/bearbeiten", () => <InvoiceEditor />),
  settings: page("/einstellungen/$tab", () => <SettingsPage />),
};

const tree = root.addChildren([
  createRoute({ getParentRoute: () => root, path: "/login", component: LoginPage, validateSearch: (s: Record<string, unknown>) => ({ next: typeof s.next === "string" ? s.next : undefined }) }),
  createRoute({ getParentRoute: () => root, path: "/setup", component: SetupPage }),
  createRoute({ getParentRoute: () => root, path: "/invite/$token", component: InvitePage }),
  createRoute({ getParentRoute: () => root, path: "/pruefen", component: ValidateGate }),
  app.addChildren([
    page("/", () => <Dashboard />),
    page("/ausgang", () => <OutgoingList />),
    page("/ausgang/neu", () => <InvoiceEditor />),
    routes.outgoingDetail,
    routes.editDraft,
    page("/eingang", () => <InboxList />),
    routes.inboxDetail,
    page("/archiv", () => <ArchivePage />),
    page("/admin", () => <AdminPage />),
    page("/auditlog", () => <AuditPage />),
    page("/einstellungen", () => <SettingsPage />),
    routes.settings,
  ]),
]);

export const router = createRouter({ routeTree: tree, defaultPreload: false });

declare module "@tanstack/react-router" {
  interface Register { router: typeof router }
}
