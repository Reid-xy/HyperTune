<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_app_icon.png" width="150" height="150" alt="HyperTune-Logo" />

# HyperTune

### Dolby Atmos auf deinem Android-Gerät nach deinem Geschmack einstellen

[简体中文](README.md) · [English](README.en.md) · [日本語](README.ja.md) · [Русский](README.ru.md) · Deutsch

[![License: AGPL v3](https://img.shields.io/badge/License-AGPL%20v3-blue.svg)](LICENSE)

</div>

---

## Was ist HyperTune?

Viele Android-Smartphones unterstützen Dolby Atmos, bieten aber nur wenige Möglichkeiten, den Klang anzupassen. Fertige Konfigurationen aus dem Internet passen möglicherweise weder zu deinem Gerät noch zu deinem persönlichen Hörgeschmack.

**Mit HyperTune kannst du den Klang selbst einstellen.**

Die oft schwer verständlichen Dolby-Audioeinstellungen werden in übersichtliche Schalter und Regler umgewandelt. So kannst du Dialoge, Stimmen, Bass, Surround-Effekte und den Equalizer nach deinen Wünschen anpassen, statt dich auf die Voreinstellungen anderer zu verlassen.

HyperTune ist nicht auf eine bestimmte Smartphone-Marke beschränkt. Dein Gerät muss Dolby Atmos unterstützen und die folgenden Voraussetzungen erfüllen.

## Was lässt sich einstellen?

HyperTune hat drei Hauptbereiche:

| Bereich | Möglichkeiten |
|:---|:---|
| **Equalizer** | Einen 10-Band-Equalizer einstellen. Linken und rechten Kanal einzeln oder gemeinsam anpassen und unterschiedliche Einstellungen für Lautsprecher und Kopfhörer speichern. |
| **Soundeffekte** | Dialog- und Sprachverbesserung, Hintergrundton, Bass, virtuellen Bass, Surround-Effekte und Lautstärkeoptionen anpassen. |
| **Info** | Gerätestatus prüfen, Sicherungen verwalten und Einstellungen wiederherstellen sowie Projektseiten öffnen. |

### Wichtigste Funktionen

- **Übersichtliche Klangregelung**: Passe Effekte mit Schaltern und Reglern an. Eine manuelle Bearbeitung von Konfigurationsdateien ist nicht nötig.
- **Hörprofile**: Wenn dein Gerät Profile wie Dynamic, Movie oder Music bereitstellt, kannst du zwischen ihnen wechseln und jedes Profil separat einstellen.
- **Getrennte Einstellungen für Lautsprecher und Kopfhörer**: Für beide Ausgabemodi lassen sich eigene Soundeffekte und Equalizer-Einstellungen speichern.
- **Einheitliche Einstellungen**: Auf Wunsch können alle Profile eines Ausgabemodus dieselben Einstellungen verwenden.
- **10-Band-Equalizer**: Verschiedene Frequenzbereiche einstellen und linken sowie rechten Kanal getrennt anpassen.
- **Anpassung an das Gerät**: HyperTune liest die auf deinem Smartphone vorhandenen Optionen aus und zeigt nur tatsächlich verfügbare Einstellungen an. Der Funktionsumfang kann je nach Gerät variieren.
- **Sichern und Wiederherstellen**: Beim ersten Einlesen wird die ursprüngliche Audiokonfiguration gesichert. Bei Bedarf kannst du sie wiederherstellen.
- **Einstellungen teilen**: Du kannst deine Einstellungen exportieren oder Konfigurationen anderer Nutzer importieren. Importiere nur Dateien aus vertrauenswürdigen Quellen.
- **Vollständiges Entfernen**: Über die Löschfunktion der App kannst du HyperTune und die zugehörigen Einstellungen entfernen.

## Voraussetzungen

**HyperTune benötigt Root-Zugriff. Ohne Root kann die App nicht verwendet werden.**

Dein Gerät muss folgende Voraussetzungen erfüllen:

- **Gerät**: Ein Android-Gerät mit Dolby-Atmos-Unterstützung und den dazugehörigen Dolby-Konfigurationsdateien im System.
- **Android-Version**: Android 13 bis Android 16.
- **Root-Zugriff**: Das Gerät muss gerootet sein und HyperTune muss Root-Berechtigung erhalten.
- **Root-Verwaltung**:
  - Magisk (einschließlich Alpha und Delta): normalerweise ohne zusätzliche Komponenten.
  - KernelSU oder APatch: benötigt eine zusätzliche Komponente zum Einhängen von Modulen, zum Beispiel [NoMount](https://github.com/maxsteeel/nomount).

HyperTune ist nicht auf bestimmte Marken beschränkt. Das bedeutet jedoch nicht, dass es garantiert auf jedem Gerät mit Dolby Atmos funktioniert. Die tatsächliche Kompatibilität hängt davon ab, ob das System eine verwendbare Dolby-Konfiguration enthält.

## Installation und Verwendung

1. Installiere HyperTune und erteile der App Root-Zugriff, wenn dein Root-Manager danach fragt.
2. Beim ersten Start prüft die App, ob dein Gerät die Voraussetzungen erfüllt.
3. Öffne **Info → Sichern & Wiederherstellen** und prüfe, ob die ursprüngliche Konfiguration gesichert wurde.
4. Passe die gewünschten Optionen unter **Equalizer** oder **Soundeffekte** an.
5. Öffne das Menü oben und wähle **Konfiguration schreiben**.
6. **Starte dein Gerät neu, damit die neuen Audioeinstellungen wirksam werden.**

Ändere bei der ersten Verwendung am besten nicht zu viele Optionen auf einmal. Beginne mit ein oder zwei Einstellungen, schreibe die Konfiguration, starte neu und prüfe das Ergebnis, bevor du weiter anpasst.

Wenn du nach dem Neustart keinen Unterschied hörst, starte das Gerät noch einmal neu und prüfe es erneut.

## Wichtige Hinweise

- Änderungen an den System-Audioeinstellungen erfordern Root-Zugriff und können Risiken mit sich bringen. Informiere dich über mögliche Folgen, bevor du die App verwendest.
- **Stelle vor Änderungen sicher, dass die ursprüngliche Konfiguration gesichert wurde.** Wenn Probleme auftreten, kannst du die Funktion **Original wiederherstellen** ausprobieren.
- Die Systeme und Dolby-Konfigurationen unterscheiden sich je nach Gerät. Daher können verfügbare Optionen und Ergebnisse variieren.
- Von anderen Nutzern geteilte Konfigurationen passen möglicherweise nicht zu deinem Gerät. Prüfe vor dem Import die Vertrauenswürdigkeit der Quelle.
- Dieses Projekt garantiert weder die Funktion auf allen Geräten noch eine bestimmte Klangqualität.
- Für Geräteschäden, Audioprobleme, Datenverlust oder Auswirkungen auf die Garantie, die durch die Verwendung dieses Projekts entstehen, bist du selbst verantwortlich.
- „Dolby Atmos“ und zugehörige Kennzeichen sind Marken von Dolby Laboratories. Dieses Projekt ist nicht mit Dolby verbunden, von Dolby autorisiert oder von Dolby unterstützt.

## Häufige Fragen

**Warum haben sich die Einstellungen nicht ausgewirkt?**

Nach dem Schreiben der Konfiguration muss das Gerät neu gestartet werden. Prüfe, ob der Schreibvorgang erfolgreich abgeschlossen wurde, und starte das Gerät neu. Falls sich weiterhin nichts ändert, versuche einen weiteren Neustart.

**Warum fehlen auf meinem Smartphone einige Soundoptionen?**

Die Dolby-Funktionen unterscheiden sich je nach Gerät. HyperTune zeigt die Optionen an, die in der Konfiguration deines Smartphones vorhanden sind. Deshalb kann die Oberfläche anders aussehen als bei anderen Nutzern.

**Kann ich HyperTune ohne Root verwenden?**

Nein. Root-Zugriff ist erforderlich, um die Dolby-Audiokonfiguration des Systems auszulesen und anzuwenden.

**Kann ich Änderungen rückgängig machen?**

Beim ersten Einlesen wird die ursprüngliche Konfiguration gesichert. Prüfe, ob die Sicherung vorhanden ist, und verwende bei Bedarf **Original wiederherstellen**.

---

## Entwicklung und Build

Dieser Abschnitt richtet sich an Mitwirkende und Nutzer, die die App selbst bauen möchten. Wenn du HyperTune nur verwenden möchtest, kannst du ihn überspringen.

### App selbst bauen

Installiere Git, eine Android-Entwicklungsumgebung und das JDK. Führe anschließend folgende Befehle aus:

```bash
git clone https://github.com/Reid-xy/HyperTune.git
cd HyperTune
./gradlew assembleRelease
```

Die APK wird hier erstellt:

```text
app/build/outputs/apk/release/app-release.apk
```

Der aktuelle Release-Build verwendet zum einfacheren Installieren und Testen die Debug-Signatur. Dies ist keine Signatur für eine offizielle Veröffentlichung. Für eine offizielle Veröffentlichung musst du eine eigene Signatur konfigurieren.

### Tests ausführen

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
```

Das Projekt enthält Unit-Tests für das Lesen und Schreiben von Konfigurationen, den Import und Export von Einstellungen, die Update-Prüfung und zugehörige Skripte.

### Projektstruktur

```text
HyperTune/
├── app/                       # Hauptanwendung
│   └── src/
│       ├── main/              # App-Code, Oberfläche und Ressourcen
│       └── test/              # Tests und Testbeispiele
├── docs/
│   └── DEVELOPMENT_STORY.md   # Dokumentation des Entwicklungsprozesses
├── LICENSE                    # Open-Source-Lizenz
└── README.md
```

## Wie ist dieses Projekt entstanden?

HyperTune entstand durch zahlreiche Gespräche zwischen dem Autor und einem KI-Programmierassistenten. Der Autor formulierte Ideen und Anforderungen, prüfte die Ergebnisse und meldete Probleme. Die KI half beim Schreiben und Überarbeiten des Codes.

Die 36 wichtigsten Entwicklungsgespräche mit den Ideen, Änderungen und Ergebnissen der einzelnen Phasen sind hier dokumentiert:

[Entwicklungsgeschichte lesen](docs/DEVELOPMENT_STORY.md)

Die Dokumentation enthält echte Gespräche, Probleme und Überarbeitungsschritte. Sie soll allen als Orientierung dienen, die sich für die Entwicklung von Projekten mit KI interessieren.

## Danksagung

Vielen Dank an die Entwickler der folgenden Open-Source-Projekte:

- HyperIsland — Referenz für das UI-Design
- [HyperCeiler](https://github.com/ReChronoRain/HyperCeiler) — Referenz für Seitenlayout und Einrichtungsablauf
- HyperLight — Ideen zur Geräteunterstützung und zum Moduldesign
- [Miuix](https://github.com/yukonggao/miuix) — UI-Komponenten
- [Jetpack Compose](https://developer.android.com/jetpack/compose) — Android-UI-Toolkit
- Alle Entwickler, die zum Android-Root- und Open-Source-Ökosystem beitragen

## Lizenz

HyperTune wird unter der Open-Source-Lizenz **[AGPL-3.0](LICENSE)** veröffentlicht.

<div align="center">

Made with ☕ and vielen KI-Gesprächen von **清高的泡泡**

</div>
