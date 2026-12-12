import { createRootRoute, createRoute, createRouter, Navigate, Outlet } from "@tanstack/react-router";
import { useEffect, useState, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { ApiError, useMe, useSetup } from "./api";
import { Shell } from "./components/Shell";
import { Loading } from "./components/ui";
import { SessionProvider } from "./session";
import { ArchivePage } from "./pages/Archive";
import { AuditPage } from "./pages/Audit";
import { Dashboard } from "./pages/Dashboard";
import { InboxDetail, InboxList } from "./pages/Inbox";
import { InvitePage, LoginPage, SetupPage } from "./pages/Auth";
import { InvoiceEditor } from "./pages/Editor";
import { OutgoingDetail, OutgoingList } from "./pages/Outgoing";
import { SettingsPage } from "./pages/Settings";
import { PublicValidate, ValidatePage } from "./pages/Validate";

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
      <Shell sourceUrl={setup.data?.sourceUrl}>{children}</Shell>
    </SessionProvider>
  );
}

function ValidateGate() {
  const me = useMe();
  if (me.isPending) return <div className="p-8"><Loading rows={4} /></div>;
  if (me.data) return <Authed><ValidatePage /></Authed>;
  return <PublicValidate />;
}

const root = createRootRoute({ component: Outlet });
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
    page("/auditlog", () => <AuditPage />),
    page("/einstellungen", () => <SettingsPage />),
    routes.settings,
  ]),
]);

export const router = createRouter({ routeTree: tree, defaultPreload: false });

declare module "@tanstack/react-router" {
  interface Register { router: typeof router }
}
