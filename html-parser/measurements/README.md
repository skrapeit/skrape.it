# Reproduce the JVM measurements

The [manifest](pages.tsv) records the key, original URL, byte length, SHA-256 and capture time of each response. Supply a directory named `pages` containing those UTF-8 responses as `<key>.html`. The snapshots are not redistributed. New responses may differ. Compare hashes before reporting results for the same corpus.

The [driver](Raw.java.in) is an isolated JDK 25 benchmark. Build `:html-parser:jvmJar :dsl:jvmJar`. Set `CP` to those jars plus Kotlin stdlib 2.5.0. From this directory use a scratch folder for the generated source and classes.

```sh
OUT="$(mktemp -d)"
sed 's/@PARSER@/it.skrape.internal.parser.Parser.Companion/g' Raw.java.in > "$OUT/Raw.java"
javac -proc:none -cp "$CP" -d "$OUT" "$OUT/Raw.java"
java -Xms2g -Xmx2g -XX:+UseG1GC -cp "$OUT:$CP" Raw $(cut -f1 pages.tsv)
```

Run each implementation with its own classpath. For jsoup 1.23.2 the replacement is `org.jsoup.parser.Parser`. For Ksoup 0.2.6 use `com.fleeksoft.ksoup.parser.Parser.Companion` with its JVM dependencies. These libraries are benchmark references only.

In [jvm.csv](jvm.csv), `corrected` denotes skrape{it}. Use the page order in each fork and rotate the three implementations by one position between forks. Every row produced by the driver starts at the `page` field. Prefix it with fork, position and parser to match the CSV. Time is nanoseconds. Allocation and heap columns are bytes. For each held document use `(during - (before + after) / 2) / copies`. Compute the median for each page within each fork, then the median of those three values. The reported totals sum ten page medians. [results.csv](results.csv) also contains the separate parse5 run, whose heap counters are specific to Node.

The measurements compare document construction. They do not require the resulting trees to be identical. See the [conformance tests](../../tools/parser-conformance/README.md) for correctness checks.
