# Belegwerk: Benutzerhandbuch

## Erste Schritte

Beim ersten Aufruf führt Belegwerk durch die Einrichtung: Konto und Organisation, Unternehmensdaten
und eine Prüfung. Im letzten Schritt wird eine Beispielrechnung mit Ihren Daten erzeugt und mit dem
offiziellen KoSIT-Validator geprüft. Ist sie gültig, können Sie Rechnungen stellen.

## Übersicht

Die Übersicht zeigt ausgestellte und empfangene Rechnungen, die Fehlerquote der Prüfungen und die
Zahl archivierter Belege im gewählten Zeitraum, außerdem die häufigsten Fehler, Rechnungen, die auf
Prüfung warten, Ihre Entwürfe und den Systemstatus. Jedes Diagramm lässt sich als Tabelle anzeigen.

## Rechnungen stellen (Ausgang)

1. **Neue Rechnung**: Kunde, Rechnungsdaten und Positionen eingeben. Rechnungssteller und
   Bankverbindung stammen aus den Unternehmensdaten.
2. Rechts sehen Sie während der Eingabe die Summen (gerundet nach EN 16931) und das Ergebnis der
   offiziellen Prüfung.
3. **Entwurf speichern**, dann **Abschließen**. Belegwerk vergibt die nächste Nummer, erzeugt
   XRechnung (XML) und ZUGFeRD (PDF/A-3), prüft beide und archiviert sie. Besteht eine Datei die
   Prüfung nicht, wird nichts abgeschlossen und keine Nummer verbraucht.
4. Abgeschlossene Rechnungen sind unveränderlich. Sie können sie als versendet oder bezahlt
   markieren, duplizieren oder eine **Gutschrift** erstellen. Eine Gutschrift über den vollen
   Betrag storniert die ursprüngliche Rechnung.

Für öffentliche Auftraggeber tragen Sie die Leitweg-ID als Käuferreferenz ein.

## Rechnungen empfangen (Eingang)

- Laden Sie XML, PDF oder ZIP hoch, oder richten Sie unter **Einstellungen → Postfächer** ein
  IMAP-Postfach ein. Belegwerk ruft ungelesene Nachrichten ab und übernimmt die Anhänge.
- Jede Datei wird geprüft und unverändert archiviert. Gleiche Dateien werden nur einmal übernommen;
  Rechnungen mit gleicher Nummer, gleichem Datum, Betrag und Lieferanten werden als „möglicherweise
  doppelt“ markiert.
- Eine PDF ohne eingebettete Rechnungsdaten ist keine E-Rechnung. Bitten Sie den Absender um eine
  XRechnung oder ZUGFeRD ab Profil EN 16931.
- **Freigeben** oder **Ablehnen** (mit Grund). Mit dem Vier-Augen-Prinzip
  (Einstellungen → Rechnungen und Prüfung) braucht eine Freigabe zwei verschiedene Personen.

## Prüfen

Unter **Prüfen** prüfen Sie beliebige Dateien oder ZIP-Archive. Der Bericht nennt Format, Profil,
den verwendeten Validator und jede Beanstandung mit Regel-ID (zum Beispiel `BR-DE-15`). Gespeichert
wird nur der Bericht, nicht die Datei. Ohne Anmeldung steht unter `/pruefen` eine Prüfung für
einzelne Dateien bereit; die Datei wird dabei nicht gespeichert.

## Archiv

Alle Originale werden einmalig und unverändert gespeichert und in einer Hash-Kette verzeichnet.
**Integrität prüfen** berechnet alle Prüfsummen und die Kette neu; das geschieht auch täglich
automatisch. Der **Prüfer-Export** enthält alle Dateien, ein Verzeichnis (JSON, CSV), Prüfsummen
und eine signierte Zusammenfassung. Die Prüfung erfolgt mit `belegwerk verify-export datei.zip`;
vergleichen Sie den angezeigten Schlüssel mit dem Signaturschlüssel unter **Archiv**.

In dieser Version werden archivierte Belege nie gelöscht.

## Verwaltung (nur Betreiber)

Der Betreiber sieht in der Seitenleiste **Verwaltung**: Zustand der Instanz, alle Benutzer (entsperren, Zwei-Faktor zurücksetzen) und alle Organisationen mit Nutzung und Integritätsprüfung. Alle Aktionen stehen im Audit-Log.

## Audit-Log

Jede sicherheits- oder datenrelevante Aktion wird mit Person, Zeitpunkt und IP-Adresse
festgehalten. Jeder Eintrag enthält den Hash des vorherigen; Änderungen würden die Kette brechen.

## Einstellungen

| Bereich | Inhalt |
| --- | --- |
| Profil | Name, Sprache, Bewegung reduzieren, Passwort, Zwei-Faktor-Authentifizierung (Authenticator-App, 8 Wiederherstellungscodes, die nur einmal angezeigt werden), aktive Sitzungen |
| Unternehmen | Rechnungsstellerdaten, IBAN (Prüfziffer wird kontrolliert) |
| Rechnungen und Prüfung | Zahlungsziel und -bedingungen, Nummernkreis (`{YYYY}`, `{YY}`, `{NNNN}`), XML-Syntax (CII oder UBL), Warnungen als Fehler, Vier-Augen-Prinzip |
| Mitglieder | Rollen ändern, entfernen, per Link einladen (7 Tage gültig) |
| Postfächer | IMAP-Postfächer anlegen, testen, abrufen, pausieren, löschen |
| Plan | Ausgabe (Community oder Cloud) und Nutzung gegenüber den Limits: Mitglieder, Rechnungen pro Monat, Postfächer. Limits verhindern nur das Anlegen neuer Einträge, nie den Zugriff auf Ihre Daten. |
| Archiv | Aufbewahrungsfrist (Standard 8 Jahre; bitte mit Ihrer Steuerberatung abstimmen) |

Rollen: Inhaber und Administratoren verwalten alles; Mitglieder erstellen, prüfen und geben frei;
Betrachter lesen; Prüfer sehen Archiv und Audit-Log und dürfen exportieren. Details:
`docs/PERMISSIONS.md`.
