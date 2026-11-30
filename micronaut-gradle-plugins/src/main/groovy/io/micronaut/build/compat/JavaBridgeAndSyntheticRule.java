/*
 * Copyright 2003-2021 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.build.compat;

import japicmp.model.BridgeModifier;
import japicmp.model.JApiClass;
import japicmp.model.JApiCompatibility;
import japicmp.model.JApiMethod;
import japicmp.model.JApiModifier;
import japicmp.model.SyntheticModifier;
import me.champeau.gradle.japicmp.report.Severity;
import me.champeau.gradle.japicmp.report.Violation;
import me.champeau.gradle.japicmp.report.ViolationTransformer;

import java.util.Optional;

/**
 * This rule turns errors on internal Java bridge methods, synthetic
 * classes and the classes Micronaut generates (bean definitions,
 * introspections, ...) into warnings.
 */
public class JavaBridgeAndSyntheticRule implements ViolationTransformer {

    @Override
    public Optional<Violation> transform(String type, Violation violation) {
        JApiCompatibility violationMember = violation.getMember();
        if (violationMember instanceof JApiMethod method
            && hasModifier(method.getBridgeModifier(), BridgeModifier.BRIDGE)) {
            return Optional.of(violation.withSeverity(Severity.warning));
        }
        if (violationMember instanceof JApiClass clazz
            && hasModifier(clazz.getSyntheticModifier(), SyntheticModifier.SYNTHETIC)) {
            return Optional.of(violation.withSeverity(Severity.warning));
        }
        if (isMicronautGenerated(type)) {
            return Optional.of(violation.withSeverity(Severity.warning));
        }
        return Optional.of(violation);
    }

    /**
     * Whether a type is one Micronaut generates, such as {@code $Foo$Definition} or
     * {@code $Foo$Introspection}: their simple names start with {@code $}. Their names carry
     * the position of the factory method they come from, so adding a bean method renames
     * them, and their members are reported on their own, not on a synthetic class.
     */
    static boolean isMicronautGenerated(String type) {
        if (type == null) {
            return false;
        }
        int lastDot = type.lastIndexOf('.');
        return type.startsWith("$", lastDot + 1);
    }

    /**
     * japicmp always reports a modifier, using the NON_ variant when the
     * member doesn't carry it, so the value must be checked on either side.
     */
    private static <T> boolean hasModifier(JApiModifier<T> modifier, T expected) {
        return modifier != null
            && (modifier.getOldModifier().filter(expected::equals).isPresent()
            || modifier.getNewModifier().filter(expected::equals).isPresent());
    }

}
