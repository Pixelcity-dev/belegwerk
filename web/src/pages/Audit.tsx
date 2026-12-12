import { useInfiniteQuery } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { api } from "../api";
import { Button, Card, Empty, ErrorState, Loading, Mono, PageHeader, Table, td, th } from "../components/ui";
import { dateTime } from "../format";
import { useSession } from "../session";

interface Entry { seq: number; actor: string; action: string; target: string | null; detail: Record<string, unknown>; ip: string | null; createdAt: string; entryHash: string }

export function AuditPage() {
  const { t } = useTranslation();
  const { base } = useSession();
  const q = useInfiniteQuery({
    queryKey: ["audit", base],
    initialPageParam: null as number | null,
    queryFn: ({ pageParam }) => api.get<Entry[]>(`${base}/audit${pageParam ? `?before=${pageParam}` : ""}`),
    getNextPageParam: (last) => (last.length === 100 ? last[last.length - 1]!.seq : null),
  });
  const rows = q.data?.pages.flat() ?? [];
  return (
    <>
      <PageHeader title={t("audit.title")} description={t("audit.description")} />
      <Card bodyClass="p-0">
        {q.isPending ? <div className="p-4"><Loading rows={6} /></div> : q.error ? <div className="p-4"><ErrorState error={q.error} retry={q.refetch} /></div>
          : rows.length === 0 ? <Empty title={t("audit.empty")} /> : (
            <>
              <Table label={t("audit.title")}>
                <thead><tr>
                  <th className={`${th} text-right`}>#</th><th className={th}>{t("common.time")}</th><th className={th}>{t("audit.actor")}</th>
                  <th className={th}>{t("audit.action")}</th><th className={th}>{t("audit.detail")}</th><th className={th}>{t("audit.ip")}</th><th className={th}>{t("audit.hash")}</th>
                </tr></thead>
                <tbody>
                  {rows.map((r) => (
                    <tr key={r.seq}>
                      <td className={`${td} text-right text-fg-3`}>{r.seq}</td>
                      <td className={`${td} whitespace-nowrap`}>{dateTime(r.createdAt)}</td>
                      <td className={`${td} max-w-56 truncate`} title={r.actor}>{r.actor}</td>
                      <td className={td}>{t(`audit.actions.${r.action}`, { defaultValue: r.action })}</td>
                      <td className={`${td} max-w-72 text-fg-2`}>{Object.entries(r.detail).map(([k, v]) => `${k}: ${Array.isArray(v) ? v.join(", ") : String(v)}`).join(" · ") || "–"}</td>
                      <td className={`${td} text-fg-2`}><Mono>{r.ip ?? "–"}</Mono></td>
                      <td className={td}><Mono className="text-fg-3">{r.entryHash.slice(0, 10)}</Mono></td>
                    </tr>
                  ))}
                </tbody>
              </Table>
              {q.hasNextPage && <div className="flex justify-center p-3"><Button size="sm" onClick={() => q.fetchNextPage()} disabled={q.isFetchingNextPage}>{t("audit.more")}</Button></div>}
            </>
          )}
      </Card>
      <p className="mt-3 text-xs text-fg-3">{t("audit.note")}</p>
    </>
  );
}
