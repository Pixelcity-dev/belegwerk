import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Download, ShieldCheck } from "lucide-react";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import { api } from "../api";
import { Alert, Button, Card, Empty, ErrorState, Input, KeyValue, Loading, Mono, PageHeader, Select, StatusChip, Table, errorText, td, th } from "../components/ui";
import { bytes, date, dateTime, money } from "../format";
import { useSession } from "../session";

interface Doc { id: string; sha256: string; size: number; mediaType: string; fileName: string; createdAt: string; retainUntil: string; createdBy: string; number: string | null; counterparty: string | null; gross: string | null; direction: "incoming" | "outgoing" | "other" }
interface Check { id: string; ok: boolean; checked: number; problems: string[]; createdAt: string }
interface Info { files: number; bytes: number; first: string | null; retainUntilMax: string | null; fingerprint: string; retentionYears: number }

export function ArchivePage() {
  const { t } = useTranslation();
  const { base, can } = useSession();
  const qc = useQueryClient();
  const [q, setQ] = useState("");
  const [direction, setDirection] = useState("");
  const params = new URLSearchParams();
  if (q) params.set("q", q);
  if (direction) params.set("direction", direction);
  const docs = useQuery({ queryKey: ["documents", base, q, direction], queryFn: () => api.get<Doc[]>(`${base}/documents?${params}`) });
  const checks = useQuery({ queryKey: ["checks", base], queryFn: () => api.get<Check[]>(`${base}/archive/checks`) });
  const info = useQuery({ queryKey: ["archive-info", base], queryFn: () => api.get<Info>(`${base}/archive/info`) });
  const verify = useMutation({ mutationFn: () => api.post<Check>(`${base}/archive/verify`), onSuccess: () => { qc.invalidateQueries({ queryKey: ["checks"] }); qc.invalidateQueries({ queryKey: ["dashboard"] }); } });
  const last = checks.data?.[0];

  return (
    <>
      <PageHeader title={t("archive.title")} description={t("archive.description")}
        actions={<>
          <Button onClick={() => verify.mutate()} disabled={verify.isPending}><ShieldCheck aria-hidden size={15} />{verify.isPending ? t("archive.verifying") : t("archive.verify")}</Button>
          {can("archive.export") && <a href={`${base}/archive/export`}><Button variant="primary"><Download aria-hidden size={15} />{t("archive.export")}</Button></a>}
        </>} />
      <div className="flex flex-col gap-4">
        {verify.error && <Alert tone="bad">{errorText(t, verify.error)}</Alert>}
        {last && !last.ok && <Alert tone="bad" title={t("archive.integrityFailed")}><ul className="list-disc pl-4">{last.problems.map((p) => <li key={p}><Mono>{p}</Mono></li>)}</ul></Alert>}
        <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
          <Card title={t("archive.integrity")}>
            {checks.isPending ? <Loading rows={2} /> : !last ? <p className="text-base text-fg-2">{t("archive.neverChecked")}</p> : (
              <KeyValue items={[
                [t("archive.lastCheck"), dateTime(last.createdAt)],
                [t("common.status"), <StatusChip key="s" status={last.ok ? "ok" : "failed"} label={last.ok ? t("archive.intact") : t("archive.tampered")} />],
                [t("archive.checkedFiles"), String(last.checked)],
              ]} />
            )}
            <p className="mt-3 text-xs text-fg-3">{t("archive.scheduleNote")}</p>
          </Card>
          <Card title={t("archive.storage")}>
            {info.data ? (
              <KeyValue items={[
                [t("archive.files"), String(info.data.files)],
                [t("archive.size"), bytes(info.data.bytes)],
                [t("archive.retention"), t("archive.retentionYears", { count: info.data.retentionYears })],
                [t("archive.fingerprint"), <Mono key="f" className="break-all">{info.data.fingerprint}</Mono>],
              ]} />
            ) : info.error ? <ErrorState error={info.error} retry={info.refetch} /> : <Loading rows={3} />}
            <p className="mt-3 text-xs text-fg-3">{t("archive.exportNote")}</p>
          </Card>
        </div>
        <Card bodyClass="p-0">
          <div className="flex flex-wrap items-center gap-3 border-b border-line px-4 py-3">
            <Input aria-label={t("common.search")} placeholder={t("archive.search")} value={q} onChange={(e) => setQ(e.target.value)} className="w-full sm:w-72" />
            <Select aria-label={t("common.direction")} value={direction} onChange={(e) => setDirection(e.target.value)} className="w-48">
              <option value="">{t("archive.allDirections")}</option>
              <option value="incoming">{t("direction.incoming")}</option>
              <option value="outgoing">{t("direction.outgoing")}</option>
            </Select>
          </div>
          {docs.isPending ? <div className="p-4"><Loading rows={5} /></div> : docs.error ? <div className="p-4"><ErrorState error={docs.error} retry={docs.refetch} /></div>
            : docs.data.length === 0 ? <Empty title={t("archive.empty")} text={t("archive.emptyText")} /> : (
              <Table label={t("archive.title")}>
                <thead><tr>
                  <th className={th}>{t("archive.file")}</th><th className={th}>{t("common.direction")}</th><th className={th}>{t("outgoing.number")}</th>
                  <th className={th}>{t("common.counterparty")}</th><th className={`${th} text-right`}>{t("common.amount")}</th>
                  <th className={th}>{t("archive.storedAt")}</th><th className={th}>{t("archive.retainUntil")}</th><th className={th}>SHA-256</th><th className={th}><span className="sr-only">{t("common.actions")}</span></th>
                </tr></thead>
                <tbody>
                  {docs.data.map((d) => (
                    <tr key={d.id} className="hover:bg-subtle">
                      <td className={`${td} max-w-60 truncate`} title={d.fileName}>{d.fileName}<span className="ml-1.5 text-xs text-fg-3">{bytes(d.size)}</span></td>
                      <td className={`${td} text-fg-2`}>{t(`direction.${d.direction}`)}</td>
                      <td className={td}>{d.number ?? "–"}</td>
                      <td className={`${td} max-w-48 truncate text-fg-2`}>{d.counterparty ?? "–"}</td>
                      <td className={`${td} text-right`}>{money(d.gross)}</td>
                      <td className={`${td} whitespace-nowrap text-fg-2`}>{dateTime(d.createdAt)}</td>
                      <td className={`${td} text-fg-2`}>{date(d.retainUntil)}</td>
                      <td className={td}><Mono className="text-fg-2" >{d.sha256.slice(0, 12)}</Mono></td>
                      <td className={`${td} text-right`}><a href={`${base}/documents/${d.id}/download`} className="text-sm text-accent hover:underline">{t("common.download")}<span className="sr-only"> {d.fileName}</span></a></td>
                    </tr>
                  ))}
                </tbody>
              </Table>
            )}
        </Card>
      </div>
    </>
  );
}
