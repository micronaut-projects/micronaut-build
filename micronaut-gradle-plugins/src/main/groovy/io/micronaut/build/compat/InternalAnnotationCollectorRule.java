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

import japicmp.model.JApiClass;
import japicmp.model.JApiCompatibility;
import japicmp.model.JApiHasAnnotations;
import japicmp.model.SyntheticModifier;
import me.champeau.gradle.japicmp.report.AbstractContextAwareViolationRule;
import me.champeau.gradle.japicmp.report.Violation;

import java.util.HashSet;

/**
 * Records the types whose violations {@link InternalAnnotationPostProcessRule} turns into warnings: the types
 * annotated with {@code @Internal}, and the types Micronaut generates (bean definitions, introspections...), which
 * are synthetic and annotated with {@code @Generated}. Micronaut numbers the bean definitions of factory methods by
 * position, so adding a bean method renames the next ones, and nothing references them by name. A removed type
 * is recognised from the baseline's metadata.
 */
public class InternalAnnotationCollectorRule extends AbstractContextAwareViolationRule {
    public static final String INTERNAL_TYPES = "micronaut.internal.types";
    public static final String GENERATED_TYPES = "micronaut.generated.types";
    private static final String GENERATED = "io.micronaut.core.annotation.Generated";

    @Override
    public Violation maybeViolation(JApiCompatibility member) {
        if (member instanceof JApiClass) {
            JApiClass jApiClass = (JApiClass) member;
            maybeRecord((JApiHasAnnotations) member, jApiClass.getFullyQualifiedName());
            if (isMicronautGenerated(jApiClass)) {
                record(GENERATED_TYPES, jApiClass.getFullyQualifiedName());
            }
        }
        return null;
    }

    private void record(String key, String name) {
        HashSet<String> types = getContext().getUserData(key);
        if (types == null) {
            types = new HashSet<>();
            getContext().putUserData(key, types);
        }
        types.add(name);
    }

    /**
     * Whether the class was generated: synthetic or annotated with Micronaut's {@code @Generated}, in the baseline
     * or in the current version. Micronaut's generated classes carry both; a hand-written class has neither,
     * whatever its name.
     */
    static boolean isMicronautGenerated(JApiClass jApiClass) {
        var synthetic = jApiClass.getSyntheticModifier();
        boolean isSynthetic = synthetic != null
            && (synthetic.getOldModifier().filter(SyntheticModifier.SYNTHETIC::equals).isPresent()
            || synthetic.getNewModifier().filter(SyntheticModifier.SYNTHETIC::equals).isPresent());
        boolean isGenerated = jApiClass.getAnnotations().stream()
            .anyMatch(ann -> ann.getFullyQualifiedName().equals(GENERATED));
        return isSynthetic || isGenerated;
    }

    private void maybeRecord(JApiHasAnnotations member, String name) {
        if (isAnnotatedWithInternal(member)) {
            HashSet<String> types = getContext().getUserData(INTERNAL_TYPES);
            if (types == null) {
                types = new HashSet<>();
                getContext().putUserData(INTERNAL_TYPES, types);
            }
            types.add(name);
        }
    }

    static boolean isAnnotatedWithInternal(JApiHasAnnotations member) {
        return member.getAnnotations()
                .stream()
                .anyMatch(ann -> ann.getFullyQualifiedName().equals("io.micronaut.core.annotation.Internal"));
    }
}
