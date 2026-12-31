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

### Dependency repositories

If settings declare no dependency repositories, `io.micronaut.build.shared.settings`
adds the mirror followed by Maven Central. Set `mavenCentralMirrorUrl` to override
the mirror. With no mirror configured, the plugin uses Maven Central directly
and warns about rate limits. Use `micronautBuild.addSnapshotRepository()` to add
Sonatype snapshots alongside the defaults.

The binary compatibility check looks up the previous release in the same mirror,
and in Maven Central if the mirror lacks the module or the preceding patch
release. To use another repository, set `baseRepository` on the `findBaseline` task.

To keep the shared defaults, move custom dependency repositories from
`build.gradle(.kts)` to `micronautBuild.additionalRepositories` in `settings.gradle(.kts)`.
This `settings.gradle` example limits the additional repository to the `com.example` group.

```groovy
micronautBuild {
    additionalRepositories {
        maven {
            url = uri('https://repo.example.com/releases')
            content { includeGroup('com.example') }
        }
    }
}
```

Gradle searches these repositories after the mirror and Maven Central.
They apply to all projects using settings repositories. Use content filters
to limit which dependencies Gradle looks up in each repository.

An explicit `dependencyResolutionManagement.repositories` list replaces the
defaults. Additional repositories are appended to that list. With Gradle's
default `PREFER_PROJECT` mode, even one project repository replaces the entire
settings list for that project. The plugin logs a migration warning and leaves
Gradle's resolution behavior unchanged. Keep `pluginManagement.repositories`
for plugin downloads.

## Available plugins

### Core plugins

* `io.micronaut.build.internal.common`
    * Configures the version to the `projectVersion` property (usually defined in `gradle.properties`).
    * Configures Java / Groovy compilation options.
    * Configures dependencies, enforcing the Micronaut BOM defined in `micronautVersion` property, as well as the version
      defined in `groovyVersion`.
    * Configures the IDEA plugin.
    * Configures Checkstyle.
    * Configures the Spotless plugin, to apply license headers.
    * Configures the test logger plugin.
* `io.micronaut.build.internal.aot-module`
    * Configures a Micronaut AOT module project.
* `io.micronaut.build.internal.base`
    * Applies the common Micronaut build extension.
    * Apply `io.micronaut.build.shared.settings` for automatic dependency repositories,
      or declare the repositories your build needs.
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
    * Sonar exclusions are unchanged by default. To append `.github/**`, set
      `micronaut.sonar.excludeSyncedCiTooling=true` in `gradle.properties`. Scanner
      exclusions override UI values, so keep the complete list in the build when
      opting in, or configure `.github/**` in the SonarQube UI.
* `io.micronaut.build.internal.scala`
    * Compiles Scala 3 sources with the Micronaut Scala compiler plugin. See [Scala support](#scala-support).
* `io.micronaut.build.internal.typescript`
    * Adds TypeScript support: every source set gets a `src/<sourceSet>/typescript` source directory compiled by a
      `compile<SourceSet>TypeScript` task (`compileTypeScript` for `main`) into the source set output.
      See [TypeScript support](#typescript-support).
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

### Scala support

The `io.micronaut.build.internal.scala` plugin compiles Scala 3 sources with the compiler plugin of
[Micronaut Scala](https://github.com/micronaut-projects/micronaut-scala). It is typically applied to a
`test-suite-scala` project so that the user guide can include Scala snippets next to the ones in the other languages:

```groovy
plugins {
    id("io.micronaut.build.internal.convention-test-library")
    id("io.micronaut.build.internal.scala")
}
```

The versions come from the version catalog (or the `scalaVersion` and `micronautScalaVersion` properties):

```toml
[versions]
scala = "3.9.0"
micronaut-scala = "1.0.0-M3"
```

The compiler plugin is published for exact Scala versions, so both have to be updated together when Micronaut Scala
moves to another Scala version. The plugin adds the Scala library to `implementation`, the compiler plugin to
`scalaCompilerPlugins` and `micronaut-runtime-scala` to `runtimeOnly`.

The compiler plugin loads the visitors of annotation processors from the classpath of the Scala compiler. Each source
set has a configuration for them, which adds the processors with their runtime dependencies:

```groovy
dependencies {
    testScalaAnnotationProcessor(projects.micronautValidationProcessor)
}
```

A build which provides the Micronaut Scala dependencies itself sets an empty version:

```groovy
micronautBuild {
    scala {
        micronautScalaVersion = ""
    }
}
```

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

### Text for some languages

A block with a role such as `[.lang-typescript]` is shown only to the readers of that language, and one with
`[.lang-java.lang-kotlin.lang-groovy]` to those of the three:

```asciidoc
[.lang-typescript]
An interface of TypeScript that has only methods is a bean type.
```

In the guide of all languages it follows the language that is selected in the samples, and it is always shown where no
sample of the page has any of its languages. The guides of one language, such as `publishGuideTypescript`, show the
blocks of their language.

### TypeScript support

The `io.micronaut.build.internal.typescript` plugin compiles those sources with the TypeScript compiler of Micronaut
core (`io.micronaut:micronaut-inject-typescript`, since 5.4.0) and runs their tests. It is typically applied to a
`test-suite-typescript` project:

```groovy
plugins {
    id("io.micronaut.build.internal.convention-test-library")
    id("io.micronaut.build.internal.typescript")
}

dependencies {
    // the annotation processors of the TypeScript sources
    typescriptCompiler(projects.micronautValidationProcessor)

    testImplementation("io.micronaut:micronaut-context-typescript")
    // runs the test files written against Vitest, *.test.ts
    testImplementation("io.micronaut:micronaut-context-typescript-vitest")
}
```

Every source set has its TypeScript sources in `src/<sourceSet>/typescript`. A `compile<SourceSet>TypeScript` task
(`compileTypeScript` for `main`) compiles them into the source set output, after the Java classes of the source set,
which they may use. The compiler and the JSON mapper it needs are added to the `typescriptCompiler` configuration with
the `micronaut` and `micronaut-serde` versions of the version catalog. The versions can be changed, or set to an empty
string to declare them manually.

The compiler of Micronaut drives the native TypeScript compiler, an npm package. The `micronaut.typescript.provision`
Gradle property has the build install it with the npm packages of the tests, without Node.js or npm:

```
./gradlew typescriptCheck -Pmicronaut.typescript.provision
```

What is installed is what a `package-lock.json` pins by hash, by default the one the compiler of Micronaut carries, so
that both compilers match. A project whose tests need more npm packages names a lock of its own. Without the property
the TypeScript sources are not compiled and the tests of the project are skipped, so that a regular build downloads
nothing; `micronaut.typescript.tsc` (or the `MICRONAUT_TYPESCRIPT_TSC` environment variable) and
`micronaut.typescript.node-modules` name a compiler and packages that are installed already.

`typescriptCheck` is a root project task that aggregates the `check` task of every project applying the plugin, and
fails where no compiler is named or installed. The "TypeScript CI" workflow of the project template runs it.

```groovy
micronautBuild {
    typescript {
        // a lock with more npm packages, which must pin the same native compiler
        lockFile = rootProject.file(".github/typescript/package-lock.json")
        // the npm packages the tests import, on their class path with the packages those need
        npmModules = ["vitest", "react"]
        // options of the annotation processors
        compilerArgs.add("-Amicronaut.jsonschema.baseUri=https://example.com/schemas")
    }
}
```

The `dependency:` macro renders the dependency of an npm project, in `package.json`, where the `dependency-npm`
document attribute is `true` (see the `BuildDependencyMacro` documentation for the `npmScope` and `npm` attributes).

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
