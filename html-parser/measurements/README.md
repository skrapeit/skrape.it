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

## Positional queries

Run `./gradlew :html-parser:benchmarkPositions` with JDK 25. For the baseline,
use the same benchmark task and JVM entry point with the parser sources from
[`f743a6bb`](https://github.com/skrapeit/skrape.it/commit/f743a6bb12a39bfd03226751813414ef69a6a6da).
Each size uses one already parsed list. The JVM warms up with 1,500 rows.
The table gives median milliseconds over seven queries after two untimed
queries per selector on Apple Silicon. Each query checks its result count.

| Rows | `li:nth-child(odd)` before | After | `li:nth-last-child(odd)` before | After |
|---:|---:|---:|---:|---:|
| 5,000 | 16.47 | 0.30 | 31.19 | 0.24 |
| 10,000 | 62.84 | 0.44 | 123.24 | 0.45 |
| 20,000 | 250.06 | 0.89 | 504.27 | 0.90 |

At 20,000 rows, `li:nth-of-type(odd)` went from 281.23 to 1.13 ms and
`li:nth-last-of-type(odd)` from 280.36 to 1.09 ms. Plain `li` took 1.08 and
0.99 ms respectively. The new implementation indexes the children once per
parent and positional predicate during a traversal. JVM warm-up and machine
load affect short queries. These measurements are not CI thresholds.
