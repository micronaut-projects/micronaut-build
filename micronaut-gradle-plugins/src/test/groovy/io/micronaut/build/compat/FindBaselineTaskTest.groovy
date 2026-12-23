package io.micronaut.build.compat

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.micronaut.build.utils.ExternalURLService
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.tasks.TaskProvider
import org.gradle.testfixtures.ProjectBuilder
import spock.lang.Shared
import spock.lang.Specification

import java.net.InetSocketAddress
import java.nio.file.Files
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class FindBaselineTaskTest extends Specification {

    @Shared
    private HttpServer mavenRepository

    private static final Map<String, AtomicInteger> requests = new ConcurrentHashMap<>()

    def setupSpec() {
        mavenRepository = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
        mavenRepository.createContext("/", FindBaselineTaskTest::serveMavenMetadata)
        mavenRepository.start()
    }

    def cleanupSpec() {
        mavenRepository.stop(0)
    }

    def "parses releases from Maven Central"() {
        def project = ProjectBuilder.builder().build()
        def downloader = ExternalURLService.registerOn(project)
        def task = project.tasks.register("findBaseline", FindBaselineTask) { task ->
            task.groupId.set("io.micronaut")
            task.artifactId.set("micronaut-core")
            task.baseRepository.set("http://127.0.0.1:${mavenRepository.address.port}")
            task.currentVersion.set("2.5.6")
            task.usesService(downloader);
            task.getDownloader().set(downloader)
            task.previousVersion.set(project.layout.buildDirectory.file("baseline.txt"))
        }
        Files.createDirectories(project.file("build").toPath())

        when:
        task.get().execute()

        then:
        def outputFile = project.file("build/baseline.txt")
        outputFile.exists()
        outputFile.text.trim() == "2.5.5"
    }

    def "handles missing resources"() {
        def project = ProjectBuilder.builder().build()
        def downloader = ExternalURLService.registerOn(project)
        def task = project.tasks.register("findBaseline", FindBaselineTask) { task ->
            task.groupId.set("io.micronaut.missing")
            task.artifactId.set("micronaut-missing")
            task.baseRepository.set("http://127.0.0.1:${mavenRepository.address.port}")
            task.currentVersion.set("2.5.6")
            task.usesService(downloader);
            task.getDownloader().set(downloader)
            task.previousVersion.set(project.layout.buildDirectory.file("baseline.txt"))
        }
        Files.createDirectories(project.file("build").toPath())

        when:
        task.get().execute()

        then:
        IllegalStateException e = thrown()
        e.message == "Could not find a previous version for 2.5.6"
    }

    def "retries transient failures to download the metadata"() {
        def project = ProjectBuilder.builder().build()
        def task = registerTask(project, "io.micronaut.flaky", "micronaut-flaky")

        when:
        task.get().execute()

        then:
        requests["/io/micronaut/flaky/micronaut-flaky/maven-metadata.xml"].get() == 3
        project.file("build/baseline.txt").text.trim() == "2.5.5"
    }

    def "reports a download that keeps failing"() {
        def project = ProjectBuilder.builder().build()
        def task = registerTask(project, "io.micronaut.broken", "micronaut-broken")
        def url = "http://127.0.0.1:${mavenRepository.address.port}/io/micronaut/broken/micronaut-broken/maven-metadata.xml"

        when:
        task.get().execute()

        then:
        GradleException e = thrown()
        e.message.startsWith("Unable to download $url after 3 attempt(s): ")
        e.message.contains("503")
        requests["/io/micronaut/broken/micronaut-broken/maven-metadata.xml"].get() == 3
        !project.file("build/baseline.txt").exists()
    }

    def "does not retry metadata that does not exist"() {
        def project = ProjectBuilder.builder().build()
        def task = registerTask(project, "io.micronaut.absent", "micronaut-absent")

        when:
        task.get().execute()

        then:
        IllegalStateException e = thrown()
        e.message == "Could not find a previous version for 2.5.6"
        requests["/io/micronaut/absent/micronaut-absent/maven-metadata.xml"].get() == 1
    }

    def "does not add a second slash to a repository URL that ends in one"() {
        given:
        def project = ProjectBuilder.builder().build()
        def task = registerTask(project, "io.micronaut", "micronaut-core", "/slash/")

        when:
        task.get().execute()

        then:
        requests["/slash/io/micronaut/micronaut-core/maven-metadata.xml"].get() == 1
        project.file("build/baseline.txt").text.trim() == "2.5.5"
    }

    def "looks metadata missing from the base repository up in the fallback repository"() {
        given:
        def project = ProjectBuilder.builder().build()
        def task = registerTask(project, "io.micronaut", "micronaut-core", "/lagging", "/central")

        when:
        task.get().execute()

        then:
        requests["/lagging/io/micronaut/micronaut-core/maven-metadata.xml"].get() == 1
        requests["/central/io/micronaut/micronaut-core/maven-metadata.xml"].get() == 1
        project.file("build/baseline.txt").text.trim() == "2.5.5"
    }

    def "does not use the fallback repository when the base repository #description"() {
        given:
        def project = ProjectBuilder.builder().build()
        def task = registerTask(project, "io.micronaut", "micronaut-core", base, "/unused")

        when:
        Exception failure = null
        try {
            task.get().execute()
        } catch (GradleException e) {
            failure = e
        }

        then:
        (failure != null) == fails
        !requests.containsKey("/unused/io/micronaut/micronaut-core/maven-metadata.xml")

        where:
        description        | base       | fails
        'has the metadata' | '/primary' | false
        'keeps failing'    | '/failing' | true
    }

    def "finds #expected for #currentVersion when the base repository only lists 2.5.4 and the fallback is #fallback"() {
        given:
        def project = ProjectBuilder.builder().build()
        def task = registerTask(project, "io.micronaut", "micronaut-core", "/stale", fallback)
        task.configure { it.currentVersion.set(currentVersion) }
        def metadata = "/io/micronaut/micronaut-core/maven-metadata.xml"
        def expectedRequests = [("/stale" + metadata): 1]
        if (lookups > 0) {
            expectedRequests[fallback + metadata] = lookups
        }
        requests.clear()

        when:
        task.get().execute()

        then:
        project.file("build/baseline.txt").text.trim() == expected
        requests.collectEntries { path, count -> [path, count.get()] } == expectedRequests

        where:
        currentVersion   | fallback   | expected | lookups
        '2.5.6-SNAPSHOT' | '/newer'   | '2.5.5'  | 1 // the mirror lags behind
        '2.5.6-SNAPSHOT' | '/failing' | '2.5.4'  | 3 // the fallback cannot be checked
        '2.5.6-SNAPSHOT' | '/missing' | '2.5.4'  | 1
        '2.5.6-SNAPSHOT' | null       | '2.5.4'  | 0
        '2.5.5-SNAPSHOT' | '/failing' | '2.5.4'  | 0 // the mirror has the preceding patch
        '2.6.0-SNAPSHOT' | '/failing' | '2.5.4'  | 0 // no preceding patch to expect
    }

    def "fails when neither repository provides a previous version"() {
        given:
        def project = ProjectBuilder.builder().build()
        def task = registerTask(project, "io.micronaut", "micronaut-core", "/missing", "/failing")

        when:
        task.get().execute()

        then:
        GradleException e = thrown()
        e.message.contains("/failing/io/micronaut/micronaut-core/maven-metadata.xml after 3 attempt(s)")
    }

    def "uses #expectedBase and falls back to #expectedFallback with the mirror '#mirror'"() {
        given:
        def project = ProjectBuilder.builder().build()
        def task = project.tasks.create("findBaseline", FindBaselineTask)

        when:
        MicronautBinaryCompatibilityPlugin.configureRepositories(task, project, mirror)

        then:
        task.baseRepository.get() == expectedBase
        task.fallbackRepository.getOrNull() == expectedFallback

        when:
        task.baseRepository.set("https://private.example.com/maven2")

        then:
        !task.fallbackRepository.isPresent()

        where:
        mirror                               | expectedBase                         | expectedFallback
        'https://mirror.example.com/maven2/' | 'https://mirror.example.com/maven2/' | 'https://repo1.maven.org/maven2'
        ''                                   | 'https://repo1.maven.org/maven2'     | null
        ' '                                  | 'https://repo1.maven.org/maven2'     | null
    }

    private TaskProvider<FindBaselineTask> registerTask(Project project, String groupId, String artifactId, String basePath = "", String fallbackPath = null) {
        def downloader = ExternalURLService.registerOn(project)
        def task = project.tasks.register("findBaseline", FindBaselineTask) { task ->
            task.groupId.set(groupId)
            task.artifactId.set(artifactId)
            task.baseRepository.set("http://127.0.0.1:${mavenRepository.address.port}${basePath}")
            if (fallbackPath != null) {
                task.fallbackRepository.set("http://127.0.0.1:${mavenRepository.address.port}${fallbackPath}")
            }
            task.currentVersion.set("2.5.6")
            task.maxAttempts.set(3)
            task.retryBackoff.set(Duration.ofMillis(10))
            task.usesService(downloader)
            task.getDownloader().set(downloader)
            task.previousVersion.set(project.layout.buildDirectory.file("baseline.txt"))
        }
        Files.createDirectories(project.file("build").toPath())
        task
    }

    private static void serveMavenMetadata(HttpExchange exchange) throws IOException {
        String path = exchange.requestURI.path
        int count = requests.computeIfAbsent(path, p -> new AtomicInteger()).incrementAndGet()
        try {
            if (path.startsWith("/failing/")
                || path == "/io/micronaut/broken/micronaut-broken/maven-metadata.xml"
                || (path == "/io/micronaut/flaky/micronaut-flaky/maven-metadata.xml" && count < 3)) {
                exchange.sendResponseHeaders(503, -1)
            } else if (path == "/io/micronaut/flaky/micronaut-flaky/maven-metadata.xml") {
                byte[] response = FindBaselineTaskTest.getResourceAsStream("/test-maven-metadata.xml").bytes
                exchange.sendResponseHeaders(200, response.length)
                exchange.responseBody.write(response)
            } else if (exchange.requestMethod == "GET" && path in ["", "/slash", "/central", "/primary", "/newer"].collect { it + "/io/micronaut/micronaut-core/maven-metadata.xml" }) {
                byte[] response = FindBaselineTaskTest.getResourceAsStream("/test-maven-metadata.xml").bytes
                exchange.responseHeaders.add("Content-Type", "application/xml; charset=utf-8")
                exchange.sendResponseHeaders(200, response.length)
                exchange.responseBody.write(response)
            } else if (path == "/stale/io/micronaut/micronaut-core/maven-metadata.xml") {
                byte[] response = "<metadata><versioning><versions>\n<version>2.5.4</version>\n</versions></versioning></metadata>".bytes
                exchange.sendResponseHeaders(200, response.length)
                exchange.responseBody.write(response)
            } else {
                exchange.sendResponseHeaders(404, -1)
            }
        } finally {
            exchange.close()
        }
    }
}
