# HTML und XML für skrape{it}

Der Einstieg bleibt `it.skrape.core.htmlDocument` bzw. `xmlDocument` aus `:html-parser`. Das Modul parst bereits dekodierte Zeichenketten. Netzwerk, Zeichendekodierung und Browserautomation bleiben getrennt.

Wir haben die Laufzeitabhängigkeit von [Ksoup 0.2.6](https://github.com/fleeksoft/ksoup/tree/0.2.6) durch einen internen, daraus abgeleiteten Parser ersetzt. Der Schwerpunkt liegt auf verlässlichen Selektorergebnissen bei fehlerhaftem HTML und weniger Speicher für große Dokumente. Wir übernehmen damit auch die Pflege des Baums, der CSS-Selektoren und der XML-Verarbeitung.

## Was hier „HTML-konform“ bedeutet

Der [HTML-Standard](https://html.spec.whatwg.org/multipage/parsing.html) definiert auch für fehlerhafte Eingaben, wie aus Zeichen erst Tokens und dann ein Baum entstehen. Daraus folgen konkrete Extraktionsergebnisse. Ein Browser schließt beispielsweise Absätze implizit, korrigiert verschachtelte Formatierungen und behandelt den Inhalt von `template` als eigenes Fragment.

```kotlin
val page = htmlDocument("<b id=x><i><s><u><em><div>a</b>x</div></i>q<p>y")
val run = page.findFirst("body > s > u > em")
check(run.findFirst("div > b#x").text == "a")
check(run.ownText == "q")
```

Genau diese Reparatur war zuvor fehlerhaft. Bei 90 gezielt variierten Eingaben stimmen nun 90 statt 60 Bäume mit Chromium und parse5 überein. Diese Beispiele sind eine zusätzliche Regression und zählen nicht als WPT.

| Parser bzw. Referenz | [HTML-Tokenizer](https://github.com/html5lib/html5lib-tests/tree/master/tokenizer) | [Statische WPT-Bäume](https://github.com/web-platform-tests/wpt/tree/master/html/syntax/parsing/resources) | Laufzeit und Einordnung |
|---|---:|---:|---|
| skrape{it} | 7.046 / 7.046 | 1.959 / 1.959 | Kotlin Multiplatform. JVM 17 und 25, Android ab API 28, iOS ARM64, Kotlin/JS im Browser und unter Node |
| [Ksoup 0.2.6](https://github.com/fleeksoft/ksoup) | 6.339 / 7.046 | 1.431 / 1.959 | Breitere KMP-Zielauswahl, auch Desktop-Native und Wasm. Hier auf der JVM gemessen |
| [jsoup 1.23.2](https://jsoup.org/download) | – | 1.487 / 1.959 | Java ab 8 und Android mit Desugaring. Hier JVM 25 |
| [Chromium 159](https://www.chromium.org/developers/how-tos/get-the-code/) in Ardia | – | 1.942 / 1.959 | Browser-Engine, hier macOS und [DOMParser](https://developer.mozilla.org/en-US/docs/Web/API/DOMParser/parseFromString) bzw. `innerHTML` |
| [parse5 8.0.1](https://parse5.js.org/) | – | 1.828 / 1.959 | JavaScript, hier Node 26.3.0 mit Standard-Baumadapter |

Der Strich bedeutet, dass es keine entsprechende Messung gibt. Die vollständigen externen Suites liefen für den Kotlin-Kern auf der JVM. Gemeinsame Tests liefen zusätzlich auf Android-Host, dem iOS-ARM64-Simulator, Node und im JS-Browser. Physische Geräte, Wasm, Windows- und Linux-Native sind durch diesen Lauf nicht verifiziert.

**Aussagegrenzen**

- Der eingefrorene Korpus umfasst 14 Tokenizer- und 62 WPT-Dateien. Die Baumwertung prüft 1.753 Dokumente und 206 Fragmente bei deaktiviertem Scripting. Attribute und Namensräume werden verglichen, benachbarte Textknoten normalisiert und echte Template-Fragmente berücksichtigt. Gewertet wird der Parserbaum vor der Anpassung für skrape{it}. Der Scraping-Zugriff macht Template-Inhalte absichtlich für normale Selektoren erreichbar.
- Die Messung vergleicht beobachtbare Bäume mit den Sollbäumen dieses Korpus. Sie erfasst auch Unterschiede der DOM-Modelle und Adapter. Behandelt man normale Template-Kinder nur für die Auswertung wie Fragmentinhalt, erzielt jsoup 1.591 Treffer. Die 17 Abweichungen der Browserreferenz sind keine Aussage über die gesamte Chromium-Konformität. Die Fälle waren bei der Entwicklung des Forks bekannt.
- Alle 7.046 Tokenizer-Fehlerlisten und 342 explizite WPT-Meldungen in 301 Tests stimmen. Die älteren WPT-Diagnosen sind nur teilweise anhand heutiger Fehlercodes vergleichbar. Die Bibliothek führt keine allgemeine Gültigkeitsprüfung von HTML durch.
- `htmlDocumentWithXmlCharacters` ist eine optionale Zeichenanpassung nach dem Baumaufbau. Sie besteht 4/4 Zusatzfälle. Sie garantiert weder gültige XML-Namen noch vollständig konformes XML. Die separate Funktion `xmlDocument` und die CSS-Syntax haben andere Prüfanforderungen.

## Scripting und die sechs Sonderfälle

`htmlDocument` lädt und startet keine Skripte. Der interne Scripting-Schalter verändert unter anderem die Behandlung von `noscript`. Im aktivierten Modus bestehen 1.939 Fälle ohne Ausführung. Sechs weitere Fälle bestehen mit einem [separaten Testhost](../tools/parser-conformance/README.md), der ausschließlich die geprüften WPT-Skripte unter Node ausführt. Die Testmengen für beide Modi überschneiden sich.

| Zwei Fälle je Gruppe | Was das Skript tut | Anforderung an den Parser |
|---|---|---|
| Formatierungen | Ändert eine ID oder die Schriftgröße eines vorhandenen Elements | Zur Rekonstruktion und zum Vergleich aktiver Formatierungen zählen die ursprünglichen Attribute |
| Tabellen | Hängt eine Tabelle direkt unter das Dokument | Ein nachfolgendes Element oder Text darf dort keinen unzulässigen Geschwisterknoten erzeugen |
| [document.write](https://html.spec.whatwg.org/multipage/dynamic-markup-insertion.html#document.write()) | Schreibt Text oder weitere Skripte in den Eingabestrom | Geschriebene Zeichen werden vor dem ungelesenen Rest verarbeitet |

Der interne Callback kann Änderungen am DOM vornehmen und Markup zurückliefern. Er ist auf 64 Aufrufe und insgesamt 1.048.576 eingefügte UTF-16-Einheiten pro Dokument begrenzt. Es gibt keine öffentliche Script-API. Der Testhost hat weder einen vollständigen Browser-DOM noch ein gemeinsames JavaScript-Umfeld über Skripte hinweg. Für externe Skripte, Ereignisse, asynchrones Nachladen und clientseitig aufgebaute Seiten bleibt ein Browser erforderlich.

## Anwendungstest mit realen Seiten

Messung vom 17. Dezember 2026. Zehn feste Seiten mit 81.380.163 Byte HTML, darunter die Debian-Paketliste und „Krieg und Frieden“. Apple Silicon, JDK 25, G1, 2 GiB Heap. Jeder Wert ist die Summe der zehn Seitenmediane. Die Zeitwerte stammen aus sechs Paaren frischer JVMs mit wechselnder Reihenfolge. Zum Extrahieren wird neu geparst, dann werden `a[href]` sowie Linktext und href gelesen. Die Spalte „Bisher“ stammt aus einem früheren Lauf mit gleichem Korpus. Ksoup und die optimierte Fassung wurden im aktuellen Lauf paarweise gemessen.

| Aufruf über skrape{it} | Ksoup 0.2.6 | Bisher | Optimiert | Gegen Ksoup |
|---|---:|---:|---:|---:|
| Parsen | 485,44 ms | 466,38 ms | 337,59 ms | −30,5 % |
| Parsen und Links auslesen | 787,95 ms | 617,61 ms | 490,63 ms | −37,7 % |
| Allokationen beim Parsen | 619,35 MiB | 405,16 MiB | 326,84 MiB | −47,2 % |
| Allokationen mit Extraktion | 1.036,07 MiB | 520,18 MiB | 440,64 MiB | −57,5 % |
| Zusätzlicher DOM-Heap nach GC | 392,69 MiB | 282,80 MiB | 280,79 MiB | −28,5 % |

Die optimierte Fassung war in allen sechs Paaren beim Parsen und beim Auslesen von Links schneller. Das fünfte Paar enthielt einen ungewöhnlich langsamen Ksoup-Lauf. Allokationen zählen auch wieder freigegebene Objekte. Der zusätzliche Heap schätzt den Platz lebender Bäume nach GC bei bereits geladenem Eingabetext. Beide Werte unterscheiden sich vom maximalen Prozessspeicher.

### Debian-Paketliste

Die [Paketliste](https://packages.debian.org/stable/allpackages) im Test umfasst 33.118.156 Byte, 554.537 Elemente und 240.958 Links. Beim Schließen von Tags durchsucht der Parser den Stapel offener Elemente direkt. Bei gewöhnlichen End-Tags entfallen dadurch mehrere kurzlebige Listen und Arrays. Die Größe des fertigen Baums ändert sich dadurch kaum.

| Aufruf über skrape{it} | Ksoup 0.2.6 | Bisher | Optimiert | Gegen Ksoup |
|---|---:|---:|---:|---:|
| Parsen | 184,56 ms | 174,69 ms | 128,57 ms | −30,3 % |
| Parsen und Links auslesen | 384,35 ms | 254,44 ms | 212,50 ms | −44,7 % |
| Allokationen beim Parsen | 215,42 MiB | 130,97 MiB | 131,04 MiB | −39,2 % |
| Allokationen mit Extraktion | 468,68 MiB | 199,16 MiB | 198,78 MiB | −57,6 % |
| Zusätzlicher DOM-Heap nach GC | 169,51 MiB | 125,14 MiB | 125,32 MiB | −26,1 % |

In sechs weiteren JVM-Paaren mit wechselnder Reihenfolge haben wir die Paketliste isoliert mit dem unmittelbar vorigen Stand verglichen. Alle sechs Male war der neue Parser schneller. Die Mediane fielen beim Parsen von 170,37 auf 129,27 ms (−24,1 %) und mit Linkextraktion von 251,36 auf 208,87 ms (−16,9 %). Die Allokationen beim Parsen blieben mit 130,97 bzw. 131,04 MiB fast gleich. Der gehaltene Heap stieg bei G1 von 125,14 auf 125,32 MiB.

## Separater Vergleich der Parser

Gleiche Seiten, direkter Aufbau eines Dokuments aus Text ohne skrape{it}-API oder Selektoren. Drei Prozesse je JVM- bzw. Node-Variante. Für Chromium verwenden wir die bereits vorliegenden Ergebnisse derselben Snapshots aus drei Ardia-Tabs. Die drei JVM-Varianten sind untereinander am besten vergleichbar.

| Direkter Aufruf | Zeit | Allokationen | Zusätzlicher Heap bei gehaltenem DOM |
|---|---:|---:|---:|
| skrape{it} | 338,76 ms | 326,84 MiB | 280,79 MiB |
| Ksoup 0.2.6 | 475,30 ms | 620,36 MiB | 392,69 MiB |
| jsoup 1.23.2 | 373,01 ms | 387,13 MiB | 346,85 MiB |
| parse5 unter Node | 2.308,75 ms | – | 1.623,66 MiB im V8-Heap |
| Chromium in Ardia | 871,10 ms | – | 339,30 MiB im GC-Heap der Engine |

Im direkten Vergleich mit jsoup benötigte skrape{it} 9,2 % weniger Zeit, allokierte 15,6 % weniger Speicher und belegte bei gehaltenem DOM 19,0 % weniger Heap. In jeder der drei JVM-Runden lag der Seitenmedian auf allen zehn Seiten unter dem von jsoup. Bei Debian benötigte skrape{it} direkt 129,19 ms und jsoup 137,43 ms. Bei „Krieg und Frieden“ war skrape{it} mit 10,08 gegenüber 10,48 ms knapp schneller, allokierte jedoch 23,00 gegenüber 17,51 MiB (+31,4 %). Der gehaltene Baum war dort 7,4 % kleiner. Die Zeitwerte hängen von JIT, Eingabe und Laufzeitumgebung ab.

In Chromium wurde nur das Parsen eines inaktiven Dokuments gemessen, ohne Netz, Rendering oder Ausführen des eingelesenen Codes. Der [CDP-Wert](https://chromedevtools.github.io/devtools-protocol/tot/Runtime/#method-getHeapUsage) `embedderHeapUsedSize` erfasst nur einen Teil des Browser-Speichers. Node misst `heapUsed`. Laufzeiten, Objektmodelle, Messgrenzen und GC unterscheiden sich. Diese Daten erlauben keine allgemeine Rangfolge über alle Plattformen.

## Architektur, Herkunft und Grenzen

### Wie der Parser die Eingabe liest

- `CharacterReader` liest zusammenhängende Text-, Tag- und Attributläufe. Ein kurzer Index wählt einen Cache-Eintrag, anschließend vergleicht der Parser den kompletten Inhalt. Auch bei einer Kollision können verschiedene Namen und Werte nicht vertauscht werden.
- Im Tokenizer führen häufige Übergänge direkt in den nächsten Zustand. Die Kette endet spätestens nach dem ersten Abschnitt eines zitierten Werts. Weitere Attribute laufen wieder über die Schleife. Mit Diagnostik bleiben die Positionsaktualisierungen an den Zustandsgrenzen erhalten.
- Der Baumaufbau entscheidet nach jedem Tag über den folgenden Lesemodus. Beispielsweise hat `<` in einem `textarea` eine andere Bedeutung als im Text eines Absatzes. Die Verarbeitung eines Dokuments bleibt deshalb sequenziell. Mehrere unabhängige Dokumente können mit getrennten Parsern parallel verarbeitet werden.

### Umfang und Wartung

- Der gemeinsame Kern unter `it.skrape.internal.parser` enthält Tokenizer, HTML- und XML-Baumaufbau. `nodes` enthält das interne DOM, `select` die CSS-Auswertung und `text` sowie `util` die Zeichen- und Stringhilfen. Nur die Regex-Anpassung für Kotlin/JS braucht eine plattformspezifische Unterscheidung. Es gibt kein separates Parserartefakt. Der Kern benötigt nur die Kotlin-Standardbibliothek. Die öffentliche API verwendet weiterhin `:dsl`.
- Die 66 Kotlin-Dateien im internen Kern umfassen 9.242 Codezeilen laut cloc einschließlich gleichartiger Plattformdateien. Tests und Korpus liegen außerhalb dieser Summe. Die [Detekt-Baseline](detekt-baseline.xml) dokumentiert 331 einzelne Befunde für die übernommene Implementierung. Kürzere Methoden und klarere Zustandsübergänge bleiben Pflegearbeit.
- Der [MIT-Hinweis](src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt) enthält beide Copyright-Vermerke. Die Übernahme stammt aus [Ksoup 0.2.6](https://github.com/fleeksoft/ksoup/commit/1285e3aa006fc0d01427bf689e579e15b0880c1c). Im gefilterten Git-Verlauf verweist `Upstream-commit` auf die ursprünglichen IDs. Bei Weiterverteilung den Hinweis mitliefern.
- Die Rekonstruktion von Formatierungen und Kopien für `selectedcontent` teilen sich ein Budget in Höhe der normalisierten Eingabelänge. Kopierte Knoten und Attribute verbrauchen dieses Budget. Für Vergleiche der aktiven Formatierungen gilt `65.536 + 256 × Länge`. Die Überschreitung beendet das Parsen mit `IllegalArgumentException`. Das sind keine allgemeinen Zeit-, Speicher- oder Tiefengrenzen. Die separate XML-Verarbeitung übernimmt höchstens 512 Attribute pro Tag.
- Vor der Umstellung eines Dienstes die eigenen Seiten mit ihren Selektoren vergleichen. Auf den zehn Seiten blieben die Extraktionsprüfsummen zum vorigen Parserstand gleich. Bei der Migration von Ksoup können sich hingegen serialisiertes HTML, Leerraum und Text ändern. Unter den zusätzlichen Browserproben gab es einen bekannten Unterschied bei verschachtelten Formularen in `template`.
- [Konformitätsprüfung und Fixture-Herkunft](../tools/parser-conformance/README.md) sowie [Projekt- und Plattformtests](../CONTRIBUTE.md) beschreiben die lokalen Prüfschritte. Der Testkorpus ist endlich. Er belegt weder vollständige HTML-Konformität noch eine Validierungsfunktion für beliebige Eingaben.
