import {
  AlertTriangle, Ban, Banknote, CheckCircle2, Clock, FileEdit, FileQuestion, Info, Send, UploadCloud, XCircle,
} from "lucide-react";
import {
  createContext, useCallback, useContext, useEffect, useId, useRef, useState,
  type ButtonHTMLAttributes, type InputHTMLAttributes, type ReactNode, type SelectHTMLAttributes, type TextareaHTMLAttributes,
} from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import { ApiError } from "../api";

const cx = (...c: (string | false | null | undefined)[]) => c.filter(Boolean).join(" ");

type Variant = "primary" | "secondary" | "ghost" | "danger";
const variants: Record<Variant, string> = {
  primary: "bg-accent text-white hover:bg-accent-hover border border-accent hover:border-accent-hover",
  secondary: "bg-surface text-fg border border-line-strong hover:bg-subtle",
  ghost: "bg-transparent text-fg-2 border border-transparent hover:bg-subtle hover:text-fg",
  danger: "bg-surface text-bad border border-bad-line hover:bg-bad-bg",
};

export function Button({ variant = "secondary", size = "md", className, ...p }: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant; size?: "sm" | "md" }) {
  return (
    <button
      type="button"
      {...p}
      className={cx(
        "inline-flex items-center justify-center gap-1.5 rounded-ctl font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-50 whitespace-nowrap",
        size === "sm" ? "h-7 px-2.5 text-sm" : "h-8 px-3 text-base",
        variants[variant], className)}
    />
  );
}

// no w-full: inside Field the flex column stretches controls; elsewhere className sets the width
const control = "min-w-0 rounded-ctl border border-line-input bg-surface px-2.5 text-base text-fg placeholder:text-fg-3 disabled:bg-subtle disabled:text-fg-2 aria-[invalid=true]:border-bad";

export function Input({ className, ...p }: InputHTMLAttributes<HTMLInputElement>) {
  return <input {...p} className={cx(control, "h-8", className)} />;
}

export function Textarea({ className, ...p }: TextareaHTMLAttributes<HTMLTextAreaElement>) {
  return <textarea {...p} className={cx(control, "py-1.5 min-h-16", className)} />;
}

export function Select({ className, ...p }: SelectHTMLAttributes<HTMLSelectElement>) {
  return <select {...p} className={cx(control, "h-8 pr-7", className)} />;
}

/** Label, control, hint and error, wired with ids so screen readers announce them together. */
export function Field({ label, hint, error, children, className }: {
  label: string; hint?: ReactNode; error?: string | null; className?: string;
  children: (props: { id: string; "aria-describedby"?: string; "aria-invalid"?: boolean }) => ReactNode;
}) {
  const id = useId();
  const desc = [hint ? `${id}-hint` : null, error ? `${id}-err` : null].filter(Boolean).join(" ") || undefined;
  return (
    <div className={cx("flex flex-col gap-1", className)}>
      <label htmlFor={id} className="text-sm font-medium text-fg">{label}</label>
      {children({ id, "aria-describedby": desc, "aria-invalid": error ? true : undefined })}
      {hint && <p id={`${id}-hint`} className="text-xs text-fg-3">{hint}</p>}
      {error && <p id={`${id}-err`} className="text-xs text-bad">{error}</p>}
    </div>
  );
}

export function Check({ label, hint, ...p }: InputHTMLAttributes<HTMLInputElement> & { label: string; hint?: string }) {
  const id = useId();
  return (
    <div className="flex items-start gap-2">
      <input id={id} type="checkbox" {...p} className="mt-0.5 size-4 rounded border-line-input accent-accent" aria-describedby={hint ? `${id}-h` : undefined} />
      <div>
        <label htmlFor={id} className="text-base text-fg">{label}</label>
        {hint && <p id={`${id}-h`} className="text-xs text-fg-3">{hint}</p>}
      </div>
    </div>
  );
}

export function Card({ title, actions, children, className, bodyClass }: { title?: ReactNode; actions?: ReactNode; children: ReactNode; className?: string; bodyClass?: string }) {
  return (
    <section className={cx("rounded-card border border-line bg-surface", className)}>
      {(title || actions) && (
        <header className="flex items-center justify-between gap-3 border-b border-line px-4 py-3">
          {title && <h2 className="text-md font-semibold">{title}</h2>}
          {actions && <div className="flex items-center gap-2">{actions}</div>}
        </header>
      )}
      <div className={bodyClass ?? "p-4"}>{children}</div>
    </section>
  );
}

export function PageHeader({ title, description, actions }: { title: string; description?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="mb-6 flex flex-wrap items-start justify-between gap-4">
      <div>
        <h1 className="text-lg font-semibold tracking-tight">{title}</h1>
        {description && <p className="mt-1 text-base text-fg-2">{description}</p>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  );
}

type Tone = "ok" | "warn" | "bad" | "neutral" | "accent";
const tones: Record<Tone, string> = {
  ok: "bg-ok-bg text-ok border-ok-line",
  warn: "bg-warn-bg text-warn border-warn-line",
  bad: "bg-bad-bg text-bad border-bad-line",
  neutral: "bg-subtle text-fg-2 border-line",
  accent: "bg-accent-subtle text-accent border-accent-subtle",
};
const statusStyle: Record<string, [Tone, typeof Info]> = {
  valid: ["ok", CheckCircle2], approved: ["ok", CheckCircle2], paid: ["ok", Banknote], finalised: ["accent", CheckCircle2],
  invalid: ["bad", XCircle], rejected: ["bad", XCircle], not_einvoice: ["warn", FileQuestion], unsupported: ["bad", XCircle],
  in_review: ["warn", Clock], received: ["neutral", Clock], draft: ["neutral", FileEdit], sent: ["accent", Send],
  cancelled: ["neutral", Ban], ok: ["ok", CheckCircle2], failed: ["bad", XCircle], unknown: ["neutral", Info],
  error: ["bad", XCircle], warning: ["warn", AlertTriangle], info: ["neutral", Info],
};

export function StatusChip({ status, label }: { status: string; label?: string }) {
  const { t } = useTranslation();
  const [tone, Icon] = statusStyle[status] ?? ["neutral", Info];
  return (
    <span className={cx("inline-flex h-6 items-center gap-1 rounded-full border px-2 text-xs font-medium whitespace-nowrap", tones[tone])}>
      <Icon aria-hidden size={13} strokeWidth={2.2} />
      {label ?? t(`status.${status}`)}
    </span>
  );
}

export function Alert({ tone = "neutral", title, children }: { tone?: Tone; title?: string; children?: ReactNode }) {
  const Icon = tone === "bad" ? XCircle : tone === "warn" ? AlertTriangle : tone === "ok" ? CheckCircle2 : Info;
  return (
    <div role={tone === "bad" ? "alert" : "status"} className={cx("flex gap-2.5 rounded-card border px-3 py-2.5 text-base", tones[tone])}>
      <Icon aria-hidden size={16} className="mt-0.5 shrink-0" />
      <div className="text-fg">
        {title && <p className="font-medium">{title}</p>}
        {children && <div className={cx(title && "mt-0.5", "text-fg-2")}>{children}</div>}
      </div>
    </div>
  );
}

export function Skeleton({ className }: { className?: string }) {
  return <div aria-hidden className={cx("skeleton h-4", className)} />;
}

export function Loading({ rows = 3 }: { rows?: number }) {
  const { t } = useTranslation();
  return (
    <div role="status" aria-label={t("common.loading")} className="flex flex-col gap-2.5">
      {Array.from({ length: rows }, (_, i) => <Skeleton key={i} className={i % 2 ? "w-2/3" : "w-full"} />)}
    </div>
  );
}

export function Empty({ title, text, action }: { title: string; text?: string; action?: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-2 px-4 py-10 text-center">
      <p className="text-base font-medium">{title}</p>
      {text && <p className="max-w-md text-base text-fg-2">{text}</p>}
      {action && <div className="mt-2">{action}</div>}
    </div>
  );
}

export function errorText(t: TFunction, e: unknown): string {
  if (e instanceof ApiError) {
    const key = `errors.${e.code}`;
    const msg = t(key, { defaultValue: "" });
    return msg || e.message;
  }
  return t("errors.network");
}

export function ErrorState({ error, retry }: { error: unknown; retry?: () => void }) {
  const { t } = useTranslation();
  return (
    <div className="flex flex-col items-start gap-3">
      <Alert tone="bad" title={t("common.loadFailed")}>{errorText(t, error)}</Alert>
      {retry && <Button size="sm" onClick={retry}>{t("common.retry")}</Button>}
    </div>
  );
}

export function KeyValue({ items }: { items: [string, ReactNode][] }) {
  return (
    <dl className="grid grid-cols-[minmax(8rem,auto)_1fr] gap-x-4 gap-y-2 text-base">
      {items.map(([k, v]) => (
        <div key={k} className="contents">
          <dt className="text-fg-2">{k}</dt>
          <dd className="min-w-0 break-words">{v ?? "–"}</dd>
        </div>
      ))}
    </dl>
  );
}

export function Mono({ children, className }: { children: ReactNode; className?: string }) {
  return <span className={cx("font-mono text-[12.5px]", className)}>{children}</span>;
}

/** Native modal dialog: focus trap, Escape and backdrop come from the platform. */
export function Dialog({ open, onClose, title, children, footer }: { open: boolean; onClose: () => void; title: string; children: ReactNode; footer?: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) d.showModal();
    if (!open && d.open) d.close();
  }, [open]);
  const titleId = useId();
  return (
    <dialog ref={ref} onClose={onClose} aria-labelledby={titleId}
      className="m-auto w-[min(32rem,calc(100vw-2rem))] rounded-card border border-line bg-surface p-0 text-fg shadow-raised">
      <div className="p-5">
        <h2 id={titleId} className="text-md font-semibold">{title}</h2>
        <div className="mt-3">{children}</div>
      </div>
      {footer && <div className="flex justify-end gap-2 border-t border-line px-5 py-3">{footer}</div>}
    </dialog>
  );
}

export function Dropzone({ onFiles, multiple = true, accept = ".xml,.pdf,.zip", disabled }: { onFiles: (f: File[]) => void; multiple?: boolean; accept?: string; disabled?: boolean }) {
  const { t } = useTranslation();
  const input = useRef<HTMLInputElement>(null);
  const [over, setOver] = useState(false);
  return (
    <div
      onDragOver={(e) => { e.preventDefault(); setOver(true); }}
      onDragLeave={() => setOver(false)}
      onDrop={(e) => { e.preventDefault(); setOver(false); if (!disabled && e.dataTransfer.files.length) onFiles([...e.dataTransfer.files]); }}
      className={cx("flex flex-col items-center gap-2 rounded-card border border-dashed px-4 py-8 text-center",
        over ? "border-accent bg-accent-subtle" : "border-line-input bg-surface")}
    >
      <UploadCloud aria-hidden className="text-fg-3" size={24} />
      <p className="text-base text-fg-2">{t("dropzone.hint")}</p>
      <Button variant="secondary" disabled={disabled} onClick={() => input.current?.click()}>{t("dropzone.choose")}</Button>
      <input ref={input} type="file" multiple={multiple} accept={accept} className="sr-only" tabIndex={-1} aria-hidden
        onChange={(e) => { if (e.target.files?.length) onFiles([...e.target.files]); e.target.value = ""; }} />
      <p className="text-xs text-fg-3">{t("dropzone.formats")}</p>
    </div>
  );
}

export function Table({ children, label }: { children: ReactNode; label: string }) {
  return (
    // focusable so keyboard users can scroll wide tables (WCAG 2.1.1)
    <div className="relative overflow-x-auto" tabIndex={0} role="region" aria-label={label}>
      <table aria-label={label} className="w-full border-collapse text-sm">{children}</table>
    </div>
  );
}
export const th = "sticky top-0 border-b border-line bg-subtle px-3 py-2 text-left text-xs font-medium text-fg-2 whitespace-nowrap";
export const td = "border-b border-line px-3 py-2 align-middle";

// ---------- toasts ----------

type Toast = { id: number; tone: Tone; text: string };
const ToastCtx = createContext<(tone: Tone, text: string) => void>(() => {});
export const useToast = () => useContext(ToastCtx);

export function ToastProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<Toast[]>([]);
  const push = useCallback((tone: Tone, text: string) => {
    const id = Date.now() + Math.random();
    setItems((x) => [...x, { id, tone, text }]);
    setTimeout(() => setItems((x) => x.filter((i) => i.id !== id)), 5000);
  }, []);
  return (
    <ToastCtx.Provider value={push}>
      {children}
      <div aria-live="polite" className="fixed right-4 bottom-4 z-50 flex w-80 flex-col gap-2">
        {items.map((i) => (
          <div key={i.id} className="rounded-card border border-line bg-surface px-3 py-2.5 text-base shadow-raised">
            <span className={cx("mr-1.5 inline-block size-2 rounded-full align-middle", i.tone === "bad" ? "bg-bad" : i.tone === "ok" ? "bg-ok" : "bg-accent")} aria-hidden />
            {i.text}
          </div>
        ))}
      </div>
    </ToastCtx.Provider>
  );
}

export { cx };
