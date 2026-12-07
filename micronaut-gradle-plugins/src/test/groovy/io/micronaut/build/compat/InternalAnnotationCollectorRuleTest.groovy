package io.micronaut.build.compat

import spock.lang.Specification

class InternalAnnotationCollectorRuleTest extends Specification {

    def "only synthetic classes named like Micronaut's generated classes count as generated"() {
        expect:
        InternalAnnotationCollectorRule.isMicronautGenerated(className, synthetic) == generated

        where:
        className                                                  | synthetic | generated
        'io.micronaut.data.$SpringDataTypeConverters$Sort2$Definition' | true  | true
        'io.micronaut.data.$Book$Introspection'                    | true      | true
        // a hand-written class may start with $
        'example.$Client'                                          | false     | false
        // a Kotlin @file:JvmSynthetic facade is synthetic but its functions are callable from Kotlin
        'example.UtilsKt'                                          | true      | false
        'example.ClientKt'                                         | true      | false
        // only the simple name counts
        'example.$internal.Client'                                 | true      | false
        'Client'                                                   | false     | false
    }
}
