package io.micronaut.build.typescript

import io.micronaut.build.AbstractFunctionalTest
import org.gradle.testkit.runner.TaskOutcome

import java.nio.file.Files
import java.nio.file.Path

/**
 * Runs the task in a build of its own, against a registry on this machine.
 */
class ProvisionTypeScriptToolsFunctionalTest extends AbstractFunctionalTest {

    private static final String TASK = ":provisionTypeScriptTools"
    private static final String LINUX = '"os": ["linux"]'
    private static final String X64 = '"cpu": ["x64"]'
    private static final String COMPILER = "node_modules/@typescript/typescript-linux-x64"

    private LocalRegistry registry
    private Path nodeModules
    private Path tarballs
    private String chai
    private byte[] chaiTarball

    def setup() {
        registry = new LocalRegistry()
        nodeModules = testDirectory.resolve("build/typescript-tools/node_modules")
        tarballs = testDirectory.resolve("kept")
        settingsFile << "rootProject.name = 'provisioning'\n"
        buildFile << """
            plugins {
                id 'io.micronaut.build.internal.typescript'
            }
            micronautBuild.typescript {
                compilerVersion = ''
                serdeVersion = ''
                if (!providers.gradleProperty('lockOfTheCompiler').present) {
                    lockFile = file('package-lock.json')
                }
            }
            dependencies {
                typescriptCompiler files('compiler.jar')
            }
            tasks.named('provisionTypeScriptTools') {
                os = providers.gradleProperty('os').orElse('linux')
                cpu = 'x64'
                libc = 'glibc'
                tarballs = file('kept')
            }
        """
        registry.publish(COMPILER, "7.1.0-beta", LocalRegistry.tarball([
                "package/lib/tsc*"    : "#!/bin/sh\necho compiled\n",
                "package/package.json": '{"name": "@typescript/typescript-linux-x64"}'
        ]), LINUX, X64)
        // a compiler and binaries of other platforms, which the registry does not have
        registry.pin("node_modules/@typescript/typescript-darwin-arm64", "7.1.0-beta", LocalRegistry.integrity([1] as byte[]),
                '"os": ["darwin"]', '"cpu": ["arm64"]')
        registry.pin("node_modules/fsevents", "2.3.3", LocalRegistry.integrity([3] as byte[]), '"os": ["darwin"]')
        // the first directory of a tarball is not always "package"
        chaiTarball = LocalRegistry.tarball([
                "chai-6.3.0/package.json"      : '{"name": "chai"}',
                "chai-6.3.0/lib/chai/assert.js": "export const assert = 1;\n"
        ])
        chai = registry.publish("node_modules/chai", "6.3.0", chaiTarball)
        registry.publish("node_modules/chai/node_modules/@types/deep-eql", "4.0.2", LocalRegistry.tarball([
                "package/index.d.ts": "export {};\n"
        ]))
        registry.writeLock(testDirectory.resolve("package-lock.json"))
    }

    def cleanup() {
        registry.close()
    }

    def "the packages of the platform are downloaded, checked and unpacked as node_modules"() {
        when:
        provision()

        then:
        result.task(TASK).outcome == TaskOutcome.SUCCESS
        filesBelow(nodeModules) == [
                ".package-lock.json",
                "@typescript/typescript-linux-x64/lib/tsc",
                "@typescript/typescript-linux-x64/package.json",
                "chai/lib/chai/assert.js",
                "chai/node_modules/@types/deep-eql/index.d.ts",
                "chai/package.json"
        ]
        Files.isExecutable(nodeModules.resolve("@typescript/typescript-linux-x64/lib/tsc"))
        !Files.isExecutable(nodeModules.resolve("chai/package.json"))
        registry.requests().size() == 3

        when: 'nothing changed'
        registry.requests().clear()
        provision()

        then:
        result.task(TASK).outcome == TaskOutcome.UP_TO_DATE
        registry.requests().empty

        when: 'the lock changed'
        registry.unpin("node_modules/chai/node_modules/@types/deep-eql")
        def added = registry.publish("node_modules/obug", "3.0.0", LocalRegistry.tarball(["package/index.js": "export {};\n"]))
        registry.writeLock(testDirectory.resolve("package-lock.json"))
        provision()

        then: 'what it added is downloaded, and what it no longer names is gone'
        registry.requests() == [added]
        Files.exists(nodeModules.resolve("obug/index.js"))
        !Files.exists(nodeModules.resolve("chai/node_modules"))

        and: 'the installed lock, by which other tasks see a nested package change, says so too'
        nodeModules.resolve(".package-lock.json").text == file("package-lock.json").text
        !nodeModules.resolve(".package-lock.json").text.contains("deep-eql")
    }

    def "the lock of the compiler pins the tools where no other lock is named"() {
        given:
        jar(["META-INF/micronaut/typescript/package-lock.json": file("package-lock.json").text])

        when:
        provision("-PlockOfTheCompiler")

        then:
        result.task(TASK).outcome == TaskOutcome.SUCCESS
        Files.exists(nodeModules.resolve("chai/package.json"))

        when: 'the compiler carries none'
        jar(["other": ""])
        failsToProvision("-PlockOfTheCompiler")

        then:
        errorOutputContains("The class path of the TypeScript compiler has no META-INF/micronaut/typescript/package-lock.json")
    }

    def "a tarball with another hash than the pinned one is refused and nothing is unpacked"() {
        given:
        byte[] tampered = chaiTarball.clone()
        tampered[tampered.length.intdiv(2)] ^= 1
        registry.serve(chai, tampered)

        when:
        failsToProvision()

        then:
        errorOutputContains("Refusing chai 6.3.0 from ${registry.address()}chai/-/chai-6.3.0.tgz: its hash is ${LocalRegistry.integrity(tampered)}")
        errorOutputContains("pins ${LocalRegistry.integrity(chaiTarball)}")
        filesBelow(nodeModules).empty
        !tarballs.toFile().list().any { it.startsWith("chai") }
    }

    def "a tarball that was changed where it is kept is downloaded again"() {
        given:
        provision()
        registry.requests().clear()
        tarballs.toFile().listFiles().find { it.name.startsWith("chai-6.3.0-") }.text = "not the tarball"
        nodeModules.toFile().deleteDir()

        when:
        provision()

        then:
        registry.requests() == [chai]
        nodeModules.resolve("chai/lib/chai/assert.js").text == "export const assert = 1;\n"
    }

    def "an offline build fails where the tools are not there and runs where the tarballs are"() {
        when:
        failsToProvision("--offline")

        then:
        errorOutputContains("Gradle is offline, and the TypeScript tools are not provisioned yet: 3 of the 3 packages")
        registry.requests().empty

        when:
        provision()
        registry.requests().clear()
        nodeModules.toFile().deleteDir()
        provision("--offline")

        then:
        result.task(TASK).outcome == TaskOutcome.SUCCESS
        registry.requests().empty
    }

    def "a registry that does not have a package fails the task without asking again"() {
        given:
        registry.pin("node_modules/missing", "1.0.0", LocalRegistry.integrity([4] as byte[]))
        registry.writeLock(testDirectory.resolve("package-lock.json"))

        when:
        failsToProvision()

        then:
        errorOutputContains("Could not download missing 1.0.0 from ${registry.address()}missing/-/missing-1.0.0.tgz")
        errorOutputContains("HTTP status 404")
        registry.requests().count { it.endsWith("/missing-1.0.0.tgz") } == 1
    }

    def "a tarball is downloaded over https or from this machine alone"() {
        given:
        registry.pinAt("node_modules/local", "1.0.0", address, LocalRegistry.integrity([5] as byte[]))
        registry.writeLock(testDirectory.resolve("package-lock.json"))

        when:
        failsToProvision()

        then:
        errorOutputContains("Refusing to download local 1.0.0 from $address")
        filesBelow(nodeModules).empty

        where:
        address << ["file:///etc/hosts", "http://registry.example/local/-/local-1.0.0.tgz"]
    }

    def "a redirect is followed under the same rule"() {
        given:
        registry.serve("/moved.tgz", chaiTarball)
        registry.redirect(chai, "/moved.tgz")

        when:
        provision()

        then:
        nodeModules.resolve("chai/lib/chai/assert.js").text == "export const assert = 1;\n"
        registry.requests().contains("/moved.tgz")

        when: "the address has a query alone, which keeps the path"
        nodeModules.toFile().deleteDir()
        tarballs.toFile().deleteDir()
        registry.redirect(chai, "?mirror=2")
        provision()

        then:
        nodeModules.resolve("chai/lib/chai/assert.js").text == "export const assert = 1;\n"
        registry.requests().contains(chai + "?mirror=2")

        when:
        nodeModules.toFile().deleteDir()
        tarballs.toFile().deleteDir()
        registry.redirect(chai, location)
        failsToProvision()

        then:
        errorOutputContains(message)
        filesBelow(nodeModules).empty
        filesBelow(tarballs).every { !it.endsWith(".part") }

        where:
        location                               | message
        "http://registry.example/chai.tgz"     | "Refusing to download chai 6.3.0 from http://registry.example/chai.tgz"
        "file:///etc/hosts"                    | "Refusing to download chai 6.3.0 from file:///etc/hosts"
        "/chai/-/chai-6.3.0.tgz"               | "more than 5 redirects"
    }

    def "a platform the lock has no compiler for fails the task"() {
        when:
        failsToProvision("-Pos=win32")

        then:
        errorOutputContains("The lock has no TypeScript compiler for win32-x64")
        registry.requests().empty
    }

    private void provision(String... arguments) {
        run(TASK, "-Pmicronaut.typescript.registry=${registry.address()}".toString(), *arguments)
    }

    private void failsToProvision(String... arguments) {
        fails(TASK, "-Pmicronaut.typescript.registry=${registry.address()}".toString(), *arguments)
        assert result.task(TASK).outcome == TaskOutcome.FAILED
    }

    private void jar(Map<String, String> entries) {
        file("compiler.jar").withOutputStream { out ->
            new java.util.jar.JarOutputStream(out).withCloseable { jar ->
                entries.each { name, text ->
                    jar.putNextEntry(new java.util.zip.ZipEntry(name))
                    jar.write(text.getBytes("UTF-8"))
                }
            }
        }
    }

    private static List<String> filesBelow(Path directory) {
        if (!Files.exists(directory)) {
            return []
        }
        def files = []
        directory.toFile().eachFileRecurse(groovy.io.FileType.FILES) {
            files << directory.relativize(it.toPath()).toString().replace(File.separatorChar, '/' as char)
        }
        files.sort()
    }
}
