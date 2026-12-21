# Development snapshots

The [CI workflow](https://github.com/skrapeit/skrape.it/actions/workflows/build.yml) publishes
development builds after checks pass on `master`. The current development line is
`2.0.0-SNAPSHOT`. Use the version in the workflow summary for all `it.skrape` dependencies.

For a [release candidate or stable version](2.0.0.md), Maven Central alone is sufficient.
To test unreleased changes in a Gradle project, add this repository alongside Maven Central.

```kotlin
repositories {
    mavenCentral()
    maven("https://central.sonatype.com/repository/maven-snapshots/") {
        mavenContent { snapshotsOnly() }
        content { includeGroup("it.skrape") }
    }
}
```

For Maven, enable snapshots for the same repository.

```xml
<repositories>
  <repository>
    <id>central-snapshots</id>
    <url>https://central.sonatype.com/repository/maven-snapshots/</url>
    <releases><enabled>false</enabled></releases>
    <snapshots><enabled>true</enabled></snapshots>
  </repository>
</repositories>
```

To refresh a mutable version, pass `--refresh-dependencies` to Gradle or `-U` to Maven.
[Snapshot retention](https://central.sonatype.org/publish/publish-portal-snapshots/) is limited.
