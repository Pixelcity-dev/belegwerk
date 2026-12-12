// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk;

import dev.pixelcity.belegwerk.archive.Archive;
import dev.pixelcity.belegwerk.archive.AuditExport;
import dev.pixelcity.belegwerk.auth.Crypto;
import dev.pixelcity.belegwerk.db.Db;
import dev.pixelcity.belegwerk.edition.Edition;
import dev.pixelcity.belegwerk.engine.Detect;
import dev.pixelcity.belegwerk.engine.Generator;
import dev.pixelcity.belegwerk.engine.InvoiceData;
import dev.pixelcity.belegwerk.engine.Report;
import dev.pixelcity.belegwerk.engine.Validator;
import dev.pixelcity.belegwerk.inbox.Inbox;
import dev.pixelcity.belegwerk.inbox.MailPoller;
import dev.pixelcity.belegwerk.invoices.Outgoing;
import dev.pixelcity.belegwerk.mail.Mailer;
import dev.pixelcity.belegwerk.web.Api;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Server and CLI in one jar. Exit codes: 0 ok, 1 invoice invalid or check failed, 2 usage or system error.
 */
public final class Main {
  public static final String VERSION = "0.1.0";

  public static void main(String[] args) throws Exception {
    String cmd = args.length == 0 ? "serve" : args[0];
    var rest = new ArrayList<>(Arrays.asList(args).subList(Math.min(1, args.length), args.length));
    boolean json = rest.remove("--json");
    int code;
    try {
      code = switch (cmd) {
        case "serve" -> serve();
        case "validate" -> validate(rest, json);
        case "create" -> create(rest, json);
        case "convert" -> convert(rest);
        case "verify-export" -> verifyExport(rest, json);
        case "doctor" -> doctor();
        case "version", "--version" -> { System.out.println("belegwerk " + VERSION + " (KoSIT validator " + Validator.KOSIT_VERSION + ", Mustangproject " + Validator.MUSTANG_VERSION + ")"); yield 0; }
        default -> usage();
      };
    } catch (IllegalArgumentException e) {
      System.err.println("error: " + e.getMessage());
      code = 2;
    }
    if (!"serve".equals(cmd)) System.exit(code);
  }

  static int usage() {
    System.err.println("""
        usage: belegwerk <command>
          serve                                   start the server (default)
          validate [--json] [--strict] FILE...    validate XML or PDF e-invoices with the official KoSIT validator
          create [--format cii|ubl|zugferd] [--out FILE] INVOICE.json
                                                  create an e-invoice from JSON and validate it
          convert --to ubl IN.xml OUT.xml         convert an XRechnung CII file to UBL
          verify-export [--json] EXPORT.zip       verify an audit export (signature, checksums, ledger)
          doctor                                  check configuration, database, validator and storage
          version
        environment: BELEGWERK_KOSIT_DIR points to the KoSIT XRechnung configuration""");
    return 2;
  }

  static int serve() {
    var cfg = Config.fromEnv();
    var validator = new Validator(cfg.kositDir());
    var db = new Db(cfg.databaseUrl(), cfg.databaseUser(), cfg.databasePassword());
    var archive = new Archive(cfg.dataDir().resolve("archive"));
    var signing = Crypto.signingKey(cfg.dataDir().resolve("keys"));
    var inbox = new Inbox(db, archive, validator, cfg.maxUploadBytes());
    var mail = new MailPoller(db, inbox, cfg.masterKey(), cfg.maxUploadBytes());
    var mailer = new Mailer(cfg.masterKey());
    var edition = Edition.load();
    var api = new Api(cfg, db, archive, validator, new Outgoing(db, archive, validator, edition, mailer), inbox, mail, signing, edition, mailer);

    var ses = Executors.newScheduledThreadPool(2);
    if (cfg.masterKey() != null) mail.start(ses);
    ses.scheduleAtFixedRate(() -> {
      try {
        for (var o : db.query("select id from organizations")) api.integrityCheck((UUID) o.get("id"), "system:scheduled-check");
        db.update("delete from sessions where expires_at < now()");
      } catch (RuntimeException e) {
        System.err.println("scheduled integrity check failed: " + e);
      }
    }, 10, 24 * 60, TimeUnit.MINUTES);

    api.create().start(cfg.port());
    System.out.println("Belegwerk " + VERSION + " (" + edition.name() + " edition) listening on port " + cfg.port() + " (" + validator.engineName() + ")");
    if (cfg.masterKey() == null) System.out.println("warning: BELEGWERK_MASTER_KEY not set; mailboxes are disabled");
    return 0;
  }

  static Validator cliValidator() {
    String dir = System.getenv().getOrDefault("BELEGWERK_KOSIT_DIR", ".cache/kosit/config");
    if (!Files.exists(Path.of(dir, "scenarios.xml"))) throw new IllegalArgumentException("KoSIT configuration not found in " + dir + " (set BELEGWERK_KOSIT_DIR or run scripts/fetch-kosit.sh)");
    return new Validator(Path.of(dir));
  }

  static int validate(List<String> args, boolean json) throws Exception {
    boolean strict = args.remove("--strict");
    if (args.isEmpty()) return usage();
    var v = cliValidator();
    var reports = new ArrayList<Report>();
    for (String a : args) {
      Path p = Path.of(a);
      for (var f : Inbox.expand(new Inbox.InFile(p.getFileName().toString(), Files.readAllBytes(p)), 50L * 1024 * 1024)) {
        if (f.bytes() != null) reports.add(v.validate(f.name(), f.bytes(), strict));
      }
    }
    if (json) System.out.println(Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(reports));
    else for (Report r : reports) printReport(r);
    return reports.stream().allMatch(Report::valid) ? 0 : 1;
  }

  static void printReport(Report r) {
    System.out.printf("%s  %s  %s %s%n", r.verdict().toUpperCase(), r.fileName(), r.syntax() == null ? "" : r.syntax(), r.profile() == null ? "" : r.profile());
    if (r.engine() != null) System.out.println("  checked with " + r.engine());
    for (var i : r.issues()) System.out.printf("  %-7s %-22s %s%n", i.severity(), i.ruleId() == null ? "" : i.ruleId(), i.message());
  }

  static int create(List<String> args, boolean json) throws Exception {
    String format = option(args, "--format", "cii"), out = option(args, "--out", null);
    if (args.size() != 1) return usage();
    InvoiceData d = Json.MAPPER.readValue(Path.of(args.getFirst()).toFile(), InvoiceData.class);
    var missing = d.missing();
    if (!missing.isEmpty()) throw new IllegalArgumentException("missing fields: " + String.join(", ", missing));
    byte[] bytes = switch (format) {
      case "cii" -> Generator.cii(d, "XRECHNUNG");
      case "ubl" -> Generator.ublFromCii(Generator.cii(d, "XRECHNUNG"));
      case "zugferd" -> Generator.zugferdPdf(d, "EN16931", "de");
      default -> throw new IllegalArgumentException("--format must be cii, ubl or zugferd");
    };
    String target = out != null ? out : d.number() + (format.equals("zugferd") ? ".pdf" : "-" + format + ".xml");
    Files.write(Path.of(target), bytes);
    Report r = cliValidator().validate(Path.of(target).getFileName().toString(), bytes, false);
    if (json) System.out.println(Json.MAPPER.writeValueAsString(r));
    else {
      System.out.println("wrote " + target);
      printReport(r);
    }
    return r.valid() ? 0 : 1;
  }

  static int convert(List<String> args) throws Exception {
    String to = option(args, "--to", null);
    if (!"ubl".equals(to) || args.size() != 2) return usage();
    byte[] in = Files.readAllBytes(Path.of(args.get(0)));
    if (!"CII".equals(Detect.inspect(in).syntax())) throw new IllegalArgumentException("input is not a CII invoice");
    Files.write(Path.of(args.get(1)), Generator.ublFromCii(in));
    System.out.println("wrote " + args.get(1));
    return 0;
  }

  static int verifyExport(List<String> args, boolean json) throws Exception {
    if (args.size() != 1) return usage();
    var v = AuditExport.verify(Path.of(args.getFirst()));
    if (json) System.out.println(Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(v));
    else {
      System.out.println(v.ok() ? "OK  audit export is intact" : "FAILED  audit export does not verify");
      System.out.println("  organisation: " + v.summary().get("organisation"));
      System.out.println("  documents:    " + v.summary().get("documents"));
      System.out.println("  exported at:  " + v.summary().get("exportedAt"));
      System.out.println("  signing key:  " + v.fingerprint() + "  (compare with the fingerprint shown in Belegwerk under Archiv)");
      for (String p : v.problems()) System.out.println("  problem: " + p);
    }
    return v.ok() ? 0 : 1;
  }

  static int doctor() {
    var cfg = Config.fromEnv();
    boolean ok = true;
    ok &= check("master key", cfg.masterKey() != null, "set BELEGWERK_MASTER_KEY (openssl rand -base64 32); needed for mailboxes");
    try {
      var v = new Validator(cfg.kositDir());
      ok &= check("validator", true, v.engineName());
    } catch (RuntimeException e) {
      ok &= check("validator", false, "cannot load KoSIT configuration from " + cfg.kositDir() + ": " + e.getMessage());
    }
    try (var db = new Db(cfg.databaseUrl(), cfg.databaseUser(), cfg.databasePassword())) {
      ok &= check("database", true, cfg.databaseUrl() + ", schema migrated");
    } catch (RuntimeException e) {
      ok &= check("database", false, "cannot connect to " + cfg.databaseUrl() + ": " + e.getMessage());
    }
    try {
      Path dir = cfg.dataDir().resolve("archive");
      Files.createDirectories(dir);
      Path probe = Files.createTempFile(dir, "doctor", ".tmp");
      Files.delete(probe);
      ok &= check("storage", true, dir.toAbsolutePath() + " is writable");
    } catch (Exception e) {
      ok &= check("storage", false, cfg.dataDir() + " is not writable: " + e.getMessage());
    }
    ok &= check("web", Files.exists(cfg.webDir().resolve("index.html")), "dashboard files in " + cfg.webDir());
    if (cfg.sourceUrl().isBlank()) System.out.println("note   BELEGWERK_SOURCE_URL is not set; AGPL-3.0 section 13 asks you to offer users the source of what you run");
    if (!cfg.secureCookies()) System.out.println("note   base url is not https; cookies are not marked Secure (fine for local use only)");
    return ok ? 0 : 1;
  }

  private static boolean check(String what, boolean ok, String detail) {
    System.out.printf("%-6s %-11s %s%n", ok ? "ok" : "FAIL", what, detail);
    return ok;
  }

  private static String option(List<String> args, String name, String def) {
    int i = args.indexOf(name);
    if (i < 0) return def;
    if (i + 1 >= args.size()) throw new IllegalArgumentException(name + " needs a value");
    String v = args.get(i + 1);
    args.remove(i + 1);
    args.remove(i);
    return v;
  }
}
