// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.archive;

import com.fasterxml.jackson.core.type.TypeReference;
import dev.pixelcity.belegwerk.Json;
import dev.pixelcity.belegwerk.auth.Crypto;
import dev.pixelcity.belegwerk.db.Db;
import dev.pixelcity.belegwerk.engine.Hashes;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.sql.Connection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Audit export for a tax auditor: all documents, manifest (JSON, CSV), SHA256SUMS, the ledger, and an
 * Ed25519-signed summary. {@code belegwerk verify-export <zip>} checks everything offline.
 */
public final class AuditExport {
  private AuditExport() {}

  public static void write(Connection c, Archive archive, KeyPair key, UUID org, String version, OutputStream raw) throws Exception {
    var docs = Db.query(c, "select id, sha256, size, media_type, file_name, created_at, retain_until from documents where org_id = ? order by created_at, id", org);
    var ledger = Db.query(c, "select seq, org_id, document_id, doc_sha256, actor, created_at, prev_hash, entry_hash from archive_ledger where org_id = ? order by seq", org);
    String orgName = (String) Db.one(c, "select name from organizations where id = ?", org).get("name");
    var sums = new StringBuilder();
    try (var zip = new ZipOutputStream(raw)) {
      var manifest = new ArrayList<Map<String, Object>>();
      var csv = new StringBuilder("id;sha256;size;media_type;file_name;created_at;retain_until;path\n");
      for (var d : docs) {
        String sha = (String) d.get("sha256");
        String path = "documents/" + sha + "/" + safeName((String) d.get("fileName"));
        put(zip, path, archive.read(sha), sums);
        var m = new LinkedHashMap<>(d);
        m.put("path", path);
        manifest.add(m);
        csv.append(String.join(";", d.get("id").toString(), sha, d.get("size").toString(), (String) d.get("mediaType"),
            csvField((String) d.get("fileName")), d.get("createdAt").toString(), d.get("retainUntil").toString(), path)).append('\n');
      }
      put(zip, "manifest.json", Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(manifest), sums);
      put(zip, "manifest.csv", csv.toString().getBytes(StandardCharsets.UTF_8), sums);
      put(zip, "ledger.json", Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(ledger), sums);
      byte[] sumBytes = sums.toString().getBytes(StandardCharsets.UTF_8);
      put(zip, "SHA256SUMS", sumBytes, null);

      var summary = new LinkedHashMap<String, Object>();
      summary.put("generator", "Belegwerk " + version);
      summary.put("organisation", orgName);
      summary.put("organisationId", org.toString());
      summary.put("exportedAt", Instant.now().toString());
      summary.put("documents", docs.size());
      summary.put("ledgerEntries", ledger.size());
      summary.put("ledgerHead", ledger.isEmpty() ? Archive.GENESIS : ledger.getLast().get("entryHash"));
      summary.put("sha256sums", Hashes.sha256(sumBytes));
      summary.put("signingKeyFingerprint", fingerprint(key.getPublic().getEncoded()));
      summary.put("verify", "belegwerk verify-export <file.zip>");
      byte[] sb = Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(summary);
      put(zip, "summary.json", sb, null);
      put(zip, "summary.sig", Base64.getEncoder().encode(Crypto.sign(key.getPrivate(), sb)), null);
      put(zip, "signing-key.pub", Base64.getEncoder().encode(key.getPublic().getEncoded()), null);
    }
  }

  public record Verification(boolean ok, List<String> problems, Map<String, Object> summary, String fingerprint) {}

  public static Verification verify(Path file) throws IOException {
    var entries = new HashMap<String, byte[]>();
    try (InputStream in = Files.newInputStream(file); var zin = new ZipInputStream(in)) {
      ZipEntry e;
      while ((e = zin.getNextEntry()) != null) entries.put(e.getName(), zin.readAllBytes());
    }
    var problems = new ArrayList<String>();
    byte[] summary = entries.get("summary.json"), sig = entries.get("summary.sig"), pub = entries.get("signing-key.pub"), sums = entries.get("SHA256SUMS");
    if (summary == null || sig == null || pub == null || sums == null) {
      return new Verification(false, List.of("Not a Belegwerk audit export (summary, signature, key or SHA256SUMS missing)"), Map.of(), null);
    }
    byte[] pubKey = Base64.getDecoder().decode(new String(pub, StandardCharsets.US_ASCII).strip());
    if (!Crypto.verify(pubKey, summary, Base64.getDecoder().decode(new String(sig, StandardCharsets.US_ASCII).strip()))) {
      problems.add("summary.json signature is invalid");
    }
    Map<String, Object> s = Json.MAPPER.readValue(summary, new TypeReference<>() {});
    if (!Hashes.sha256(sums).equals(s.get("sha256sums"))) problems.add("SHA256SUMS does not match the signed summary");
    int listed = 0;
    for (String line : new String(sums, StandardCharsets.UTF_8).split("\n")) {
      if (line.isBlank()) continue;
      listed++;
      String sha = line.substring(0, 64), path = line.substring(66);
      byte[] data = entries.get(path);
      if (data == null) problems.add("missing file: " + path);
      else if (!Hashes.sha256(data).equals(sha)) problems.add("checksum mismatch: " + path);
    }
    long docFiles = entries.keySet().stream().filter(k -> k.startsWith("documents/")).count();
    if (docFiles + 3 != listed) problems.add("SHA256SUMS lists " + listed + " files, export contains " + (docFiles + 3));

    List<Map<String, Object>> ledger = Json.MAPPER.readValue(entries.getOrDefault("ledger.json", "[]".getBytes()), new TypeReference<>() {});
    String prev = Archive.GENESIS;
    for (var l : ledger) {
      String expect = Archive.entryHash((String) l.get("prevHash"), UUID.fromString((String) l.get("orgId")),
          UUID.fromString((String) l.get("documentId")), (String) l.get("docSha256"), (String) l.get("actor"), Instant.parse((String) l.get("createdAt")));
      if (!prev.equals(l.get("prevHash")) || !expect.equals(l.get("entryHash"))) problems.add("ledger entry " + l.get("seq") + " does not chain");
      prev = (String) l.get("entryHash");
      String sha = (String) l.get("docSha256");
      if (entries.keySet().stream().noneMatch(k -> k.startsWith("documents/" + sha + "/"))) problems.add("ledger entry " + l.get("seq") + ": document missing");
    }
    if (!prev.equals(s.get("ledgerHead"))) problems.add("ledger head does not match the signed summary");
    String fp = fingerprint(pubKey);
    if (!fp.equals(s.get("signingKeyFingerprint"))) problems.add("signing key does not match the fingerprint in the summary");
    return new Verification(problems.isEmpty(), problems, s, fp);
  }

  public static String fingerprint(byte[] publicKey) {
    String h = Hashes.sha256(publicKey).substring(0, 32);
    return String.join(":", h.split("(?<=\\G.{4})"));
  }

  private static void put(ZipOutputStream zip, String name, byte[] data, StringBuilder sums) throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    zip.write(data);
    zip.closeEntry();
    if (sums != null) sums.append(Hashes.sha256(data)).append("  ").append(name).append('\n');
  }

  static String safeName(String n) {
    String s = n.replaceAll("[^A-Za-z0-9._-]", "_");
    return s.isEmpty() || s.startsWith(".") ? "file" + s : s;
  }

  private static String csvField(String s) { return "\"" + s.replace("\"", "\"\"") + "\""; }
}
