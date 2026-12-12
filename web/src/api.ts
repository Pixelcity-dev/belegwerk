import { useQuery } from "@tanstack/react-query";

/** A problem+json error from the API. `code` is translated via `errors.<code>` in the catalogues. */
export class ApiError extends Error {
  constructor(public status: number, public code: string, detail: string, public body: Record<string, unknown> = {}) {
    super(detail);
  }
}

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  const init: RequestInit = { method, credentials: "same-origin", headers: { "X-Belegwerk-Request": "1" } };
  if (body instanceof FormData) init.body = body;
  else if (body !== undefined) {
    init.body = JSON.stringify(body);
    (init.headers as Record<string, string>)["Content-Type"] = "application/json";
  }
  const res = await fetch(path, init);
  if (res.status === 204) return undefined as T;
  const type = res.headers.get("Content-Type") ?? "";
  const data = type.includes("json") ? await res.json() : await res.text();
  if (!res.ok) {
    const p = typeof data === "object" && data ? (data as Record<string, unknown>) : {};
    throw new ApiError(res.status, String(p.code ?? "internal"), String(p.detail ?? res.statusText), p);
  }
  return data as T;
}

export const api = {
  get: <T,>(p: string) => request<T>("GET", p),
  post: <T,>(p: string, b?: unknown) => request<T>("POST", p, b),
  put: <T,>(p: string, b?: unknown) => request<T>("PUT", p, b),
  patch: <T,>(p: string, b?: unknown) => request<T>("PATCH", p, b),
  del: <T,>(p: string) => request<T>("DELETE", p),
  upload: <T,>(p: string, files: File[]) => {
    const fd = new FormData();
    files.forEach((f) => fd.append("files", f, f.name));
    return request<T>("POST", p, fd);
  },
};

export type Role = "owner" | "admin" | "member" | "viewer" | "auditor";
export type Permission = "read" | "validate" | "invoices.write" | "inbox.write" | "inbox.decide" | "settings.manage"
  | "members.manage" | "archive.export" | "audit.read";

export interface Me {
  id: string; email: string; name: string; language: "de" | "en"; operator: boolean; twoFactor: boolean; edition: string; upgradeUrl: string;
  orgs: { id: string; name: string; role: Role }[];
  permissions: Record<Permission, Role[]>;
}

export interface Issue { severity: "error" | "warning" | "info"; part: "xml" | "pdfa"; ruleId: string | null; location: string | null; line: number | null; message: string }
export interface Summary { number: string | null; issueDate: string | null; typeCode: string | null; sellerName: string | null; sellerVatId: string | null; buyerName: string | null; grossAmount: number | null; payableAmount: number | null; currency: string | null }
export interface Report {
  verdict: "valid" | "invalid" | "not_einvoice" | "unsupported"; fileName: string; container: string | null; syntax: string | null;
  profile: string | null; guideline: string | null; engine: string | null; sha256: string; summary: Summary | null; issues: Issue[];
}
/** A stored report row (validation_reports). */
export interface StoredReport { id: string; source: string; fileName: string; verdict: Report["verdict"]; container: string | null; syntax: string | null; profile: string | null; engine: string | null; errors: number; warnings: number; issues: Issue[]; sha256: string; createdAt: string }

export interface Party { name?: string; street?: string; zip?: string; city?: string; country?: string; vatId?: string; taxId?: string; email?: string; contactName?: string; contactPhone?: string; contactEmail?: string }
export interface Line { name: string; description?: string; quantity: string; unit: string; unitPrice: string; vatCategory: string; vatRate: string; exemptionReason?: string }
export interface InvoiceData {
  typeCode?: string; number?: string | null; issueDate?: string; dueDate?: string | null; deliveryDate?: string | null; periodStart?: string | null; periodEnd?: string | null;
  currency?: string; buyerReference?: string; orderReference?: string; precedingInvoice?: string | null; precedingInvoiceDate?: string | null;
  paymentTerms?: string; note?: string; seller?: Party | null; buyer?: Party; payment?: unknown; lines: Line[];
}
export interface Totals { net: string; vat: string; gross: string; payable: string; breakdown: { category: string; rate: string; basis: string; amount: string }[] }
export interface Outgoing {
  id: string; status: "draft" | "finalised" | "sent" | "paid" | "cancelled"; typeCode: string; number: string | null; data: InvoiceData;
  buyerName: string | null; issueDate: string | null; net: string | null; vat: string | null; gross: string | null; currency: string;
  relatedInvoiceId: string | null; xmlDocumentId: string | null; pdfDocumentId: string | null; finalisedAt: string | null; createdAt: string; updatedAt: string;
  report?: StoredReport;
}
export interface Incoming {
  id: string; status: "received" | "valid" | "invalid" | "in_review" | "approved" | "rejected"; verdict: Report["verdict"]; source: string; fileName: string;
  number: string | null; issueDate: string | null; sellerName: string | null; sellerVatId: string | null; gross: string | null; currency: string | null;
  duplicateOf: string | null; documentId: string; createdAt: string; mailbox?: string | null; rejectReason?: string | null;
  firstApprovedByName?: string | null; decidedByName?: string | null; decidedAt?: string | null; report?: StoredReport;
}
export interface Org {
  id: string; name: string; street: string | null; zip: string | null; city: string | null; country: string; vatId: string | null; taxId: string | null;
  email: string | null; contactName: string | null; contactPhone: string | null; contactEmail: string | null; iban: string | null; bic: string | null;
  paymentDays: number; paymentTerms: string | null; numberPattern: string; xmlSyntax: "CII" | "UBL"; retentionYears: number;
  warningsAsErrors: boolean; fourEyes: boolean;
}

export function useMe() {
  return useQuery({ queryKey: ["me"], queryFn: () => api.get<Me>("/api/v1/me"), retry: false, staleTime: 60_000 });
}

export function useSetup() {
  return useQuery({ queryKey: ["setup"], queryFn: () => api.get<{ needed: boolean; publicValidator: boolean; sourceUrl: string | null }>("/api/v1/setup"), staleTime: 60_000 });
}
