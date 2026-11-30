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

import japicmp.model.JApiChangeStatus;
import japicmp.model.JApiClass;
import japicmp.model.JApiCompatibility;
import japicmp.model.JApiHasAnnotations;
import japicmp.model.SyntheticModifier;
import me.champeau.gradle.japicmp.report.AbstractContextAwareViolationRule;
import me.champeau.gradle.japicmp.report.Violation;

import java.util.HashSet;

/**
 * Records the types whose violations {@link InternalAnnotationPostProcessRule} turns into warnings: the types
 * annotated with {@code @Internal}, and the types Micronaut generates (bean definitions, introspections...).
 * Micronaut numbers the bean definitions of factory methods by position, so adding a bean method renames the next
 * ones, and nothing references them by name.
 */
public class InternalAnnotationCollectorRule extends AbstractContextAwareViolationRule {
    public static final String INTERNAL_TYPES = "micronaut.internal.types";
    public static final String GENERATED_TYPES = "micronaut.generated.types";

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
     * Whether Micronaut generated the class, decided from the baseline when the class exists there, so that a
     * hand-written class replaced by a generated one keeps its errors: see {@link #isMicronautGenerated(String, boolean)}.
     */
    static boolean isMicronautGenerated(JApiClass jApiClass) {
        var synthetic = jApiClass.getSyntheticModifier();
        boolean inBaseline = jApiClass.getChangeStatus() != JApiChangeStatus.NEW;
        boolean isSynthetic = synthetic != null
            && (inBaseline ? synthetic.getOldModifier() : synthetic.getNewModifier())
                .filter(SyntheticModifier.SYNTHETIC::equals).isPresent();
        return isMicronautGenerated(jApiClass.getFullyQualifiedName(), isSynthetic);
    }

    /**
     * Whether a class is one Micronaut generates: synthetic, which javac never makes a source class, and named the
     * way Micronaut names the classes it generates, with a simple name starting with {@code $}
     * ({@code $Foo$Definition}, {@code $Foo$Introspection}...). Neither alone is enough: a hand-written class may be
     * named {@code $Client}, and a Kotlin {@code @file:JvmSynthetic} facade is synthetic but callable from Kotlin.
     *
     * @param className the fully qualified class name
     * @param synthetic whether the class is synthetic
     * @return whether Micronaut generated the class
     */
    static boolean isMicronautGenerated(String className, boolean synthetic) {
        return synthetic && className.startsWith("$", className.lastIndexOf('.') + 1);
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
