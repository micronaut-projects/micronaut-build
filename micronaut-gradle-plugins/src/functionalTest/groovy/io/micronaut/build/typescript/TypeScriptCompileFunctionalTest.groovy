package io.micronaut.build.typescript

import io.micronaut.build.AbstractFunctionalTest
import org.gradle.testkit.runner.TaskOutcome

class TypeScriptCompileFunctionalTest extends AbstractFunctionalTest {

    def setup() {
        withFakeCompiler()
        settingsFile << """
            rootProject.name = 'typescript-sources'
            include 'fake-compiler'
        """
        buildFile << """
            plugins {
                id 'io.micronaut.build.internal.typescript'
            }

            micronautBuild.typescript {
                compilerVersion = ''
                serdeVersion = ''
                compilerArgs.add('-Akey=value')
            }

            dependencies {
                typescriptCompiler project(':fake-compiler')
            }

            sourceSets.main.typescript.srcDir 'src/missing/typescript'
            sourceSets.test.typescript.exclude 'example/other/**'
        """
        file("tools/tsc").text = "1"
        file("node_modules/vitest/package.json").text = '{"version": "5.1.0"}'
        file("src/main/typescript/example/app.ts").text = "export class App {}"
        file("src/main/java/example/Helper.java").text = "package example; public class Helper {}"
        file("src/test/typescript/example/hello.test.ts").text = "import { App } from './app';"
        file("src/test/typescript/example/other/left-out.ts").text = "export class LeftOut {}"
    }

    def "the sources of each source set are compiled into its output"() {
        when:
        run 'testClasses', *tools()

        then: 'main sees its Java classes, and its directory is compiled as it is'
        def main = compiled("main")
        main["--sources"] == path("src/main/typescript")
        main["--tsc"] == path("tools/tsc")
        main["--node-modules"] == path("node_modules")
        main["--classpath"].split(File.pathSeparator).contains(path("build/classes/java/main"))
        main["files"] == "example/app.ts"
        main["options"] == "-Akey=value"

        and: 'the tests are compiled against the jar of the application, and without what is excluded'
        def test = compiled("test")
        test["--sources"] == path("build/tmp/compileTestTypeScript/sources/0")
        test["--classpath"].split(File.pathSeparator).contains(path("build/libs/typescript-sources.jar"))
        test["files"] == "example/hello.test.ts"

        when: 'an excluded source changes'
        file("src/test/typescript/example/other/left-out.ts").text = "export class Changed {}"
        run 'testClasses', *tools()

        then:
        result.task(':compileTypeScript').outcome == TaskOutcome.UP_TO_DATE
        result.task(':compileTestTypeScript').outcome == TaskOutcome.UP_TO_DATE

        when: 'another compiler is at the same path'
        file("tools/tsc").text = "2"
        run 'compileTypeScript', *tools()

        then:
        result.task(':compileTypeScript').outcome == TaskOutcome.SUCCESS
    }

    def "npm packages are written to the class path of the tests"() {
        when:
        run 'packageNpmModules', *tools()

        then:
        file("build/npm-modules/packaged.txt").text == "${path('node_modules')} vitest"
    }

    def "what the build installs is what the sources are compiled with"() {
        given:
        buildFile << """
            tasks.named('provisionTypeScriptTools') {
                // in place of a download
                actions.clear()
                doLast {
                    def packages = nodeModules.get().asFile
                    ['typescript-darwin-arm64', 'typescript-darwin-x64', 'typescript-linux-x64', 'typescript-linux-arm64'].each {
                        def tsc = new File(packages, "@typescript/\$it/lib/tsc")
                        tsc.parentFile.mkdirs()
                        tsc.text = 'installed'
                    }
                }
            }
        """

        when:
        run 'testClasses', 'packageNpmModules', '-Pmicronaut.typescript.provision', '--configuration-cache'

        then:
        compiled("main")["--node-modules"] == path("build/typescript-tools/node_modules")
        compiled("main")["--tsc"].startsWith(path("build/typescript-tools/node_modules/@typescript/typescript-"))
        file("build/npm-modules/packaged.txt").text == "${path('build/typescript-tools/node_modules')} vitest"
    }

    def "a package below another that changes compiles and packages again"() {
        given: 'packages whose description at the top stays as it is'
        file("node_modules/.package-lock.json").text = '{"packages": {"node_modules/vitest/node_modules/chai": {"version": "1.0.0"}}}'
        run 'testClasses', 'packageNpmModules', *tools()

        when:
        file("node_modules/.package-lock.json").text = '{"packages": {"node_modules/vitest/node_modules/chai": {"version": "1.0.1"}}}'
        run 'testClasses', 'packageNpmModules', *tools()

        then:
        result.task(':compileTypeScript').outcome == TaskOutcome.SUCCESS
        result.task(':packageNpmModules').outcome == TaskOutcome.SUCCESS
    }

    def "a build without a compiler has nothing of an earlier one that had it"() {
        given:
        buildFile << """
            tasks.register('testClasspath') {
                def classpath = sourceSets.test.runtimeClasspath
                doLast { println "test class path: " + classpath.files.name }
            }
        """

        when:
        run 'jar', 'testClasses', 'packageNpmModules', 'testClasspath', *tools()

        then:
        jarEntries().contains("compiled.properties")
        outputContains("npm-modules")

        when: 'no packages are named'
        buildFile << "micronautBuild.typescript.npmModules = []\n"
        run 'packageNpmModules', 'testClasspath', *tools()

        then:
        result.task(':packageNpmModules').outcome == TaskOutcome.SKIPPED
        outputDoesNotContain("npm-modules")

        when: 'no compiler is'
        run 'jar', 'testClasspath'

        then:
        !jarEntries().contains("compiled.properties")
        jarEntries().contains("example/Helper.class")
    }

    def "a test written in TypeScript is found, and its failure is one of the check of the workflow"() {
        given:
        file("src/test/typescript/example/failing.test.ts").text = "test('fails', () => {});"
        buildFile << """
            dependencies {
                testImplementation files(${junit()})
            }
            // as the convention plugins do
            tasks.named('test') {
                useJUnitPlatform()
            }
        """

        when:
        fails 'typescriptCheck', *tools()

        then:
        result.task(':test').outcome == TaskOutcome.FAILED
        file("build/test-results/test/TEST-example.FailingTest.xml").text.contains("the test of the TypeScript sources")
    }

    def "without a compiler nothing is compiled, and the check of the workflow fails"() {
        when:
        run 'check'

        then:
        result.task(':compileTypeScript').outcome == TaskOutcome.SKIPPED
        result.task(':compileTestTypeScript').outcome == TaskOutcome.SKIPPED
        result.task(':packageNpmModules').outcome == TaskOutcome.SKIPPED
        !file("build/classes/typescript/main").exists()

        when:
        fails 'typescriptCheck'

        then:
        errorOutputContains("-Pmicronaut.typescript.provision has the build install one")
    }

    private List<String> tools() {
        ["-Pmicronaut.typescript.tsc=${path('tools/tsc')}".toString(), "-Pmicronaut.typescript.node-modules=${path('node_modules')}".toString()]
    }

    private List<String> jarEntries() {
        new java.util.zip.ZipFile(file("build/libs/typescript-sources.jar")).withCloseable { it.entries()*.name }
    }

    // the libraries this test runs with, for one that runs without a repository
    private static String junit() {
        System.getProperty("java.class.path").split(File.pathSeparator)
            .findAll { new File(it).name =~ /^(junit-|opentest4j|apiguardian|jspecify)/ }
            .collect { "'" + it.replace('\\', '/') + "'" }
            .join(", ")
    }

    private String path(String child) {
        testDirectory.toRealPath().resolve(child).toString()
    }

    private Map<String, String> compiled(String sourceSet) {
        file("build/classes/typescript/$sourceSet/compiled.properties").readLines().collectEntries {
            def at = it.indexOf('=')
            [it.substring(0, at), it.substring(at + 1)]
        }
    }

    /**
     * Writes a project that stands in for the TypeScript compiler of Micronaut: its tools record what they are given.
     */
    private void withFakeCompiler() {
        file("fake-compiler/build.gradle") << """
            plugins {
                id 'java-library'
            }
            dependencies {
                compileOnly files(${junit()})
            }
        """
        file("fake-compiler/src/main/java/example/FailingTest.java") << '''
            package example;

            public class FailingTest {
                @org.junit.jupiter.api.Test
                void fails() {
                    throw new AssertionError("the test of the TypeScript sources");
                }
            }
        '''
        file("fake-compiler/src/main/java/io/micronaut/typescript/tool/TypeScriptCompile.java") << '''
            package io.micronaut.typescript.tool;

            import java.io.File;
            import java.io.InputStream;
            import java.nio.file.Files;
            import java.nio.file.Path;
            import java.nio.file.StandardCopyOption;
            import java.util.ArrayList;
            import java.util.HashMap;
            import java.util.List;
            import java.util.Map;
            import java.util.stream.Stream;

            public class TypeScriptCompile {
                public static void main(String[] args) throws Exception {
                    Map<String, String> named = new HashMap<>();
                    List<String> lines = new ArrayList<>();
                    List<String> options = new ArrayList<>();
                    for (int i = 0; i < args.length; i++) {
                        if (args[i].startsWith("-A")) {
                            options.add(args[i]);
                        } else {
                            lines.add(args[i] + "=" + args[i + 1]);
                            named.put(args[i], args[++i]);
                        }
                    }
                    lines.add("options=" + String.join(",", options));
                    List<String> files = new ArrayList<>();
                    for (String directory : named.get("--sources").split(File.pathSeparator)) {
                        Path root = Path.of(directory);
                        try (Stream<Path> found = Files.walk(root)) {
                            found.filter(Files::isRegularFile)
                                .map(file -> root.relativize(file).toString().replace(File.separatorChar, '/'))
                                .sorted()
                                .forEach(files::add);
                        }
                    }
                    lines.add("files=" + String.join(",", files));
                    Files.write(Path.of(named.get("--output"), "compiled.properties"), lines);
                    if (files.contains("example/failing.test.ts")) {
                        try (InputStream test = TypeScriptCompile.class.getResourceAsStream("/example/FailingTest.class")) {
                            Path target = Path.of(named.get("--output"), "example/FailingTest.class");
                            Files.createDirectories(target.getParent());
                            Files.copy(test, target, StandardCopyOption.REPLACE_EXISTING);
                        }
                    }
                }
            }
        '''
        file("fake-compiler/src/main/java/io/micronaut/typescript/tool/NpmPackages.java") << '''
            package io.micronaut.typescript.tool;

            import java.nio.file.Files;
            import java.nio.file.Path;

            public class NpmPackages {
                public static void main(String[] args) throws Exception {
                    Files.writeString(Path.of(args[1], "packaged.txt"), args[0] + " " + args[2]);
                }
            }
        '''
    }
}
