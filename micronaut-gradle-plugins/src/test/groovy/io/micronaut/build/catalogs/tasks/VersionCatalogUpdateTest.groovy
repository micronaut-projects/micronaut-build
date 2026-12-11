package io.micronaut.build.catalogs.tasks

import com.sun.net.httpserver.HttpServer
import org.gradle.testfixtures.ProjectBuilder
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentLinkedQueue

import static io.micronaut.build.catalogs.tasks.VersionCatalogUpdate.maybeRejectVersionByMinorMajor
import static io.micronaut.build.utils.VersionParser.parse

class VersionCatalogUpdateTest extends Specification {

    def "requests the Maven metadata path with one separator after the repository base"() {
        given:
        String metadataPath = '/maven2/org/slf4j/slf4j-api/maven-metadata.xml'
        def requests = new ConcurrentLinkedQueue<String>()
        def repository = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
        repository.createContext('/') { exchange ->
            try {
                String path = exchange.requestURI.rawPath
                requests.add(path)
                if (path == metadataPath) {
                    byte[] body = '<metadata><versioning><versions><version>2.0.17</version></versions></versioning></metadata>'
                        .getBytes(StandardCharsets.UTF_8)
                    exchange.sendResponseHeaders(200, body.length)
                    exchange.responseBody.write(body)
                } else {
                    exchange.sendResponseHeaders(404, -1)
                }
            } finally {
                exchange.close()
            }
        }
        repository.start()

        def task = ProjectBuilder.builder().build().tasks.create('updateCatalog', VersionCatalogUpdate)
        task.repositoryBaseUris.set([URI.create("http://127.0.0.1:${repository.address.port}/maven2${suffix}")])

        when:
        def versions = task.fetchVersions('org.slf4j', 'slf4j-api')

        then:
        requests.toList() == [metadataPath]
        versions == [parse('2.0.17')]

        cleanup:
        repository?.stop(0)

        where:
        suffix << ['', '/', '//']
    }

    def "tests rejection rules"() {
        def rules = Mock(VersionCatalogUpdate.CandidateDetails)
        def id = "io.micronaut:micronaut-core"

        when:
        maybeRejectVersionByMinorMajor(
                allowMajorUpdate,
                allowMinorUpdate,
                parse(currentVersion),
                parse(candidateVersion)
                ,
                rules
        )

        then:
        reject * rules.rejectCandidate(_)

        where:
        allowMajorUpdate | allowMinorUpdate | currentVersion | candidateVersion | reject
        false            | false            | '1.0.0'        | '2.0.0'          | 1
        false            | false            | '1.0.0'        | '1.1.0'          | 1
        false            | false            | '1.0.0'        | '1.0.1'          | 0
        false            | true             | '1.0.0'        | '1.1.0'          | 0
        false            | true             | '1.0.0'        | '2.0.0'          | 1
        true             | false            | '1.0.0'        | '2.0.0'          | 0
        true             | false            | '1.0.0'        | '1.1.0'          | 1
        true             | false            | '1.0.0'        | '1.0.1'          | 0
        true             | true             | '1.0.0'        | '2.0.0'          | 0
        true             | true             | '1.0.0'        | '1.1.0'          | 0
        true             | true             | '1.0.0'        | '1.0.1'          | 0
    }
}
