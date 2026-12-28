# Local preview of skrape

Use the verified archive for your OS and CPU. Extract into a fresh private
directory. Run the following in that directory. There is no global install,
JVM, account or browser. The local preview accepts HTML files and UTF-8
stdin. It does not navigate, run JavaScript or download anything.

```sh
./skrape --version
./skrape capabilities --json
./skrape extract page.html --recipe offer.json
./skrape validate job.json
./skrape run job.json --save baseline --save-inputs
./skrape explain baseline --source shop
./skrape replay baseline --offline
./skrape test job.json --against baseline --key variant
./skrape diff baseline baseline --key variant
```

The example extracts `NX1-256-BK` and 49900 cents, skipping the accessory.
A matching test and an unchanged diff exit 0. Exit 2 signals a rejected
invocation, 3 means the results need review and 4 means failure. Inspect
each source's diagnostics and coverage. Confirm the currency, variant and
delivery conditions before ranking offers. No money comparison is inferred.

Use a new baseline name for every save. The example saves the supplied
public fixture in full. Retain private HTML only with approval. The default
limit is 65,536 bytes per input, with up to 64 sources per job. Save the
versioned archive and matching baseline together for reproducible replay.
Keep the previous version to roll back. To uninstall, delete the extracted
directory after moving any saved runs you intend to keep.
