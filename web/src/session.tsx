import { createContext, useContext, type ReactNode } from "react";
import type { Me, Permission, Role } from "./api";

interface Session {
  me: Me;
  org: { id: string; name: string; role: Role };
  setOrg: (id: string) => void;
  can: (p: Permission) => boolean;
  /** API path prefix for the current organisation. */
  base: string;
}

const Ctx = createContext<Session | null>(null);

export function SessionProvider({ me, orgId, setOrg, children }: { me: Me; orgId: string | null; setOrg: (id: string) => void; children: ReactNode }) {
  const org = me.orgs.find((o) => o.id === orgId) ?? me.orgs[0];
  if (!org) return null;
  const can = (p: Permission) => me.permissions[p]?.includes(org.role) ?? false;
  return <Ctx.Provider value={{ me, org, setOrg, can, base: `/api/v1/orgs/${org.id}` }}>{children}</Ctx.Provider>;
}

export function useSession(): Session {
  const s = useContext(Ctx);
  if (!s) throw new Error("useSession outside SessionProvider");
  return s;
}

export function useMaybeSession(): Session | null {
  return useContext(Ctx);
}
