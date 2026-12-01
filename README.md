# micronaut-build [![Maven Central](https://img.shields.io/maven-central/v/io.micronaut.build.internal/micronaut-gradle-plugins.svg?label=Maven%20Central)](https://search.maven.org/artifact/io.micronaut.build.internal/micronaut-gradle-plugins)

Micronaut internal Gradle plugins. Not intended to be used in user's projects.

## Usage

The plugins are published in Maven Central:

```groovy
buildscript {
    dependencies {
        classpath "io.micronaut.build.internal:micronaut-gradle-plugins:<version>"
    }
}
```

Kotlin-specific build plugins are published separately:

```groovy
buildscript {
    dependencies {
        classpath "io.micronaut.build.internal:micronaut-kotlin-build-plugins:<version>"
    }
}
```

Then apply the individual plugins as needed.

### Catalog imports and BOMs

Configure the platform version in `gradle/libs.versions.toml`:

```toml
[versions]
micronaut-platform = "5.2.5"
# Optional overrides for the standard catalogs:
# micronaut = "5.2.22"
# micronaut-test = "5.1.1"
# micronaut-logging = "2.1.0"
```

Then import catalogs in `settings.gradle(.kts)`:

```groovy
import io.micronaut.build.MicronautBom

micronautBuild {
    importMicronautCatalog() // mn, mnTest, mnLogging
    importMicronautCatalog(MicronautBom.REACTOR) // mnReactor + BOM constraints
    importMicronautCatalog(MicronautBom.SQL, false) // mnSql catalog only
}
```

The configured platform is applied automatically; no platform library alias or
catalog import is required. It can also be selected with the
`micronautPlatformVersion` Gradle property. No platform version is bundled into
the plugin, so the consuming project controls platform upgrades.

For platform catalog aliases only, use
`importMicronautCatalogFromGAV("io.micronaut.platform:micronaut-platform:5.2.5")`.
This exposes `mnPlatform` without requiring a platform selector or activating
the imported BOM. Any configured platform still controls automatic dependency
management independently, even if the imported catalog uses a different version.

Enum imports apply their BOM by default; pass `false` for catalog-only access.
The deprecated one-argument string overload remains catalog-only. To migrate
`importMicronautCatalog("micronaut-sql")` without changing that behavior, use
`importMicronautCatalog(MicronautBom.SQL, false)`. Removing `false` explicitly opts
into applying the module BOM and can change resolved versions. The two-argument
string overload continues to honor its boolean argument. Configured platform
application is independent of these overload defaults.

BOMs supply version constraints; they do not add missing library dependencies.

### Version selection

For named imports, the enum supplies Maven coordinates, so no local BOM library
declaration is required. Versions are selected in this order:

1. A local library version matching the BOM's group and artifact, including
   existing version-reference and rich-version handling.
2. The BOM version in the configured platform catalog.
3. The BOM version in the core catalog.

Lookup matches Maven coordinates rather than catalog alias names. If no version
is found, the import fails and requests an explicit local version. The selected
version is used for both the catalog and its included BOM.

The no-argument import selects the standard catalogs using these selectors:

| Catalog | Local `[versions]` key | Gradle property |
| --- | --- | --- |
| `mn` | `micronaut` | `micronautVersion` |
| `mnTest` | `micronaut-test` | `micronautTestVersion` |
| `mnLogging` | `micronaut-logging` | `micronautLoggingVersion` |

Each uses its local key first, then its Gradle property, then the configured
platform. Without a platform, core requires an explicit version; test and logging
retain their built-in defaults. A configured platform missing a required entry
fails unless an explicit override is supplied. Existing manually declared
`mnTest` and `mnLogging` catalogs are preserved. Their version selectors choose
catalogs and do not independently enforce test/logging BOM versions.

Core platform fallback is initialized during `settingsEvaluated`, before project
configuration. `getMicronautVersion()` reads the stored value without resolving
catalogs or changing repositories. Catalog imports can look up versions earlier
when needed.

Enum imports retain accessor names such as `mnReactor`, `mnSql`, and `mnSerde`;
`MicronautBom.TEST_RESOURCES` creates `mnTestResources`. Use the no-argument call
for the standard `mn` catalog: `MicronautBom.CORE` creates `mnCore`. The enum lists
known Micronaut BOMs; inferred versions depend on the selected platform/core.
Third-party BOMs generally do not publish compatible version catalogs.

### Dependency management

The configured platform supplies versions only to local compile, runtime, test,
and annotation-processor classpaths. It is not added to published variants or
POM imports, so consumers do not inherit the platform used to build a module.

Included module BOMs feed implementation, test, and annotation-processor classpaths
through `globalBoms` or the application's `micronautBoms` bucket. Plain Java
projects receive the required wiring without applying Micronaut project plugins
or creating a `micronautBuild` extension. When the extension exists,
`micronautBuild.enableBom = false` disables this management, including when a
module plugin adds it after Java. Without the extension, management defaults to
enabled. Manually declared BOM dependencies remain under the project's control.

All BOMs use normal `platform()` dependencies, without automatic enforcement.
A local override selects the catalog and requested BOM version; it does not
force dependency versions or guarantee a downgrade over competing requests.
Gradle's normal conflict resolution applies to both local and published module
BOM dependencies. Overlapping BOMs must be compatible, including their imported
BOM constraints.

Verify dependency graphs, compilation, and publications when adopting this management.

## Available plugins

### Core plugins

* `io.micronaut.build.internal.common`
    * Configures the version to the `projectVersion` property (usually defined in `gradle.properties`).
    * Configures Java / Groovy compilation options.
    * Configures dependency versions using the Micronaut BOM defined in `micronautVersion` property, as well as the version
      defined in `groovyVersion`.
    * Configures the IDEA plugin.
    * Configures Checkstyle.
    * Configures the Spotless plugin, to apply license headers.
    * Configures the test logger plugin.
* `io.micronaut.build.internal.aot-module`
    * Configures a Micronaut AOT module project.
* `io.micronaut.build.internal.base`
    * Applies the common Micronaut build extension.
* `io.micronaut.build.internal.base-module`
    * Configures a base Micronaut module project.
* `io.micronaut.build.internal.binary-compatibility-check`
    * Configures binary compatibility checks for published APIs.
* `io.micronaut.build.internal.bom`
    * Configures a Micronaut BOM project.
* `io.micronaut.build.internal.dependency-updates`
    * Configures the `com.github.ben-manes.versions` plugin to check for outdated dependencies.
* `io.micronaut.build.internal.develocity`
    * Configures Develocity build scan and build cache integration.
* `io.micronaut.build.internal.docs`
    * Configures Micronaut user guide, configuration reference, API documentation, and documentation archive tasks.
* `io.micronaut.build.internal.java-base`
    * Configures Java compilation defaults for Micronaut projects.
* `io.micronaut.build.internal.kotlin-base`
    * Configures Kotlin compilation defaults for Micronaut projects.
* `io.micronaut.build.internal.module`
    * Configures a standard Micronaut module project.
* `io.micronaut.build.internal.parent`
    * Configures root-project conventions for Micronaut builds.
* `io.micronaut.build.internal.parent-publishing`
    * Configures root-project publishing conventions.
* `io.micronaut.build.internal.publishing`
    * Configures publishing to Sonatype OSSRH and Maven Central.
* `io.micronaut.build.internal.python`
    * Adds Python (Pyronaut) compilation support: every source set gets a `src/<sourceSet>/python` source directory
      compiled by a `compile<SourceSet>Python` task (`compilePython` for `main`) into the source set output.
      See [Python support](#python-support).
* `io.micronaut.build.internal.quality-checks`
    * Applied automatically by the `common` plugin; configures Checkstyle, Jacoco and Sonar.
* `io.micronaut.build.internal.quality-reporting`
    * To be applied to the root project only; it consumes and aggregates the reports produced by the `quality-checks` plugin. 
* `io.micronaut.build.internal.version-catalog-updates`
    * Configures dependency update checks for projects that use Gradle version catalogs.
* `io.micronaut.build.shared.settings`
    * Configures shared settings conventions for Micronaut builds.

### Kotlin plugins

* `io.micronaut.build.internal.kotlin`
    * Configures Kotlin support for Micronaut projects.
* `io.micronaut.build.internal.kotlin-kapt`
    * Configures Kotlin annotation processing with KAPT.
* `io.micronaut.build.internal.kotlin-ksp`
    * Configures Kotlin symbol processing with KSP.

### Python support

The `io.micronaut.build.internal.python` plugin compiles Python sources with the Pyronaut compiler shipped with
Micronaut core (`io.micronaut:micronaut-inject-python` and `io.micronaut:micronaut-context-python`). It is typically
applied to a `test-suite-python` project so that the user guide can include Python snippets next to the Java, Kotlin
and Groovy ones:

```groovy
plugins {
    id("io.micronaut.build.internal.convention-test-library")
    id("io.micronaut.build.internal.python")
}
```

The compiler dependencies are added to the `pyronautCompiler` configuration using the `micronaut` version of the
version catalog (or the `micronautVersion` property). The version can be changed, or set to an empty string to
declare the `pyronautCompiler` dependencies manually, which is what Micronaut core does since it builds the compiler:

```groovy
micronautBuild {
    python {
        compilerVersion = "" // declare the compiler dependencies manually
    }
}

dependencies {
    pyronautCompiler(projects.micronautInjectPython)
    pyronautCompiler(projects.micronautContextPython)
}
```

Python tests need a GraalVM runtime and are slow, so the `Test` tasks of a project applying the plugin only run
when the `python-ci` Gradle property is set. The dedicated "Python CI" GitHub workflow of the project template runs
`./gradlew pythonCheck -Ppython-ci` on GraalVM: `pythonCheck` is a root project task aggregating the `check` task
of every project applying the plugin (a build can register `pythonCheck` in its root project itself to add other
projects to it). The regular CI still compiles the Python sources. The test convention can be changed with:

```groovy
micronautBuild {
    python {
        testsEnabled = true
    }
}
```

A large Python test suite can be split across several CI jobs: the workflow runs one job per shard with
`./gradlew pythonCheck -Ppython-ci -Ppython-ci-shard=<index>/<count>` (a 1-based index, for example `2/4` for the
second of four jobs), and every `Test` task then only runs the test classes assigned to that shard. Classes are
assigned by the hash of their top level class name, so nested classes run with their declaring class and every job
computes the same partition. The `micronautBuild.python.testShard` property overrides the Gradle property, and a
build which adds projects without Python sources to `pythonCheck` itself shards their tests with
`MicronautPythonPlugin.shardTests(project)`.

Annotation processor options (the `-Akey=value` arguments `JavaCompile` takes through `options.compilerArgs`) can
be passed to the Python compiler for every compile task of the project, or per task. They are appended after the
options the plugin sets itself, and reach type element visitors through `VisitorContext.getOptions()`:

```groovy
micronautBuild {
    python {
        compilerArgs.add("-Amicronaut.jsonschema.baseUri=https://example.com/schemas")
    }
}

tasks.named("compileTestPython") {
    compilerArgs.add("-Amicronaut.openapi.project.dir=${projectDir}")
}
```

Python sources are compiled after the Java classes of the source set, so a test suite whose Python sources use
Java classes of the same project should declare:

```groovy
tasks.named("compileTestPython") {
    dependsOn(tasks.named("classes"))
    classpath.from(sourceSets.main.output)
}
```

The documentation `snippet::` macro looks up Python snippets in `test-suite-python/src/test/python`, with the
`io/` prefix of the package removed (`snippet::io.micronaut.docs.Foo` resolves to
`test-suite-python/src/test/python/micronaut/docs/Foo.py`), and the `dependency:` macro renders a `pyproject.toml`
snippet for Pyronaut next to the Gradle and Maven ones (see the `BuildDependencyMacro` documentation for the
`pyronautScope` and `pyronaut` attributes).

### TypeScript snippets

The `snippet::` macro looks up TypeScript snippets in `test-suite-typescript/src/test/typescript`, by the whole
package: `snippet::io.micronaut.docs.Foo` resolves to `test-suite-typescript/src/test/typescript/io/micronaut/docs/Foo.ts`.
A test written against a TypeScript test runner declares no class and is named by the convention of the runners, so
where there is no `Foo.ts` the snippet is the test file of that name, `Foo.test.ts` or `Foo.spec.ts`. The `project`,
`project-base`, `source` and `source-typescript` attributes apply as for the other languages, and the tags of a
snippet are `// tag::name[]` comments as in Java.

A module that has a project for a language logs a warning for every snippet without a file in that language. While
the snippets of a language are still being written, name the language in the `snippet-optional-languages` document
attribute, a list separated by commas, to leave those warnings out:

```groovy
tasks.withType(PublishGuideTask).configureEach {
    properties.put("snippet-optional-languages", "typescript")
}
```

TypeScript snippets are not highlighted yet: the bundled highlight.js has no grammar for the language.

## Configuration options

Default values are:

```groovy
micronautBuild {
    javaVersion = 25
    testJavaVersion = JavaVersion.current().majorVersion as Integer

    checkstyleVersion = '12.1.0'

    dependencyUpdatesPattern = /(?i).+(-|\.?)(b|M|RC|Dev)\d?.*/

    enforcedPlatform = false
    enableProcessing = false
    enableBom = true
}
```

By default, the build uses Gradle's source and target compatibility settings so
projects continue to work with only the current JDK installed. Gradle
Toolchains remain opt-in: set `USE_GRADLE_TOOLCHAINS` to an empty value or
`true` to use `micronautBuild.javaVersion` for compilation toolchains and
`micronautBuild.testJavaVersion` for `Test` task launchers. Set
`USE_GRADLE_TOOLCHAINS=false` or leave it unset to keep the default single-JDK
behavior.

### Lambda desugaring (trial)

The `micronautBuild.desugarLambdas` Gradle property switches on a trial of build-time lambda desugaring
([#956](https://github.com/micronaut-projects/micronaut-build/issues/956)) in modules that apply
`io.micronaut.build.internal.base-module`: `true` for every module, or a comma-separated list of project names,
with or without their `micronaut-` prefix (for example `-PmicronautBuild.desugarLambdas=core,inject`). A
`desugarLambdas` task writes a copy of `compileJava`'s output in which lambda and method-reference call sites call
classes generated at build time, the `jar` task packs that copy instead of `compileJava`'s output, and the sites
rewritten and kept are reported in `build/reports/desugarLambdas/main.txt`. Tests, javadoc, the sources jar and
the IDE keep the compiler's output. Without the property the build is unchanged.

Also, to pin a dependency to a particular version:

```groovy
micronautBuild {
    resolutionStrategy {
        force "com.rabbitmq:amqp-client:${rabbitVersion}"
    }    
}
```

You can use [the same DSL as in Gradle](https://docs.gradle.org/current/dsl/org.gradle.api.artifacts.ResolutionStrategy.html).
