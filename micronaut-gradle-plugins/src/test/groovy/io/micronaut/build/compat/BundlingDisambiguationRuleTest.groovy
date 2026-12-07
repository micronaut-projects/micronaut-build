package io.micronaut.build.compat

import org.gradle.api.attributes.Bundling
import org.gradle.api.attributes.MultipleCandidatesDetails
import spock.lang.Specification

class BundlingDisambiguationRuleTest extends Specification {

    def "with #requested requested and #candidates available, #expected is chosen"() {
        given:
        def details = new Details(consumerValue: requested == null ? null : bundling(requested), candidateValues: candidates.collect { bundling(it) } as Set)

        when:
        new MicronautBinaryCompatibilityPlugin.BundlingDisambiguationRule().execute(details)

        then:
        details.chosen?.name == expected

        where:
        requested  | candidates                              | expected
        'external' | ['shadowed', 'embedded']                | 'embedded'
        'external' | ['embedded', 'shadowed', 'external']    | 'external'
        'shadowed' | ['embedded', 'shadowed']                | 'shadowed'
        null       | ['shadowed', 'embedded']                | 'embedded'
        'external' | ['shadowed']                            | null
    }

    private static Bundling bundling(String name) {
        new Bundling() {
            @Override
            String getName() {
                name
            }

            @Override
            String toString() {
                name
            }
        }
    }

    private static class Details implements MultipleCandidatesDetails<Bundling> {
        Bundling consumerValue
        Set<Bundling> candidateValues
        Bundling chosen

        @Override
        Bundling getConsumerValue() {
            consumerValue
        }

        @Override
        Set<Bundling> getCandidateValues() {
            candidateValues
        }

        @Override
        void closestMatch(Bundling candidate) {
            chosen = candidate
        }
    }
}
