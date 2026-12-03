package com.furnistore.commons.test;

import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import jakarta.persistence.Entity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

/**
 * CLAUDE.md coding conventions as executable rules. Each service checks them in one test:
 * <pre>
 * &#64;AnalyzeClasses(packages = "com.furnistore.inventory", importOptions = ImportOption.DoNotIncludeTests.class)
 * class ArchitectureTest {
 *     &#64;ArchTest static final ArchRule rules = FurniStoreArchitectureRules.ALL;
 * }
 * </pre>
 * Rules allow empty matches so a service without, say, a domain package yet still passes.
 */
public final class FurniStoreArchitectureRules {

    /** Constructor injection only. */
    public static final ArchRule NO_FIELD_INJECTION = NO_CLASSES_SHOULD_USE_FIELD_INJECTION.allowEmptyShould(true);

    /** Domain code knows nothing about HTTP, servlets or the outer layers. */
    public static final ArchRule DOMAIN_IS_INDEPENDENT = noClasses()
            .that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework.web..", "org.springframework.http..", "jakarta.servlet..",
                    "..api..", "..infrastructure..")
            .allowEmptyShould(true)
            .because("the domain layer must not depend on web or infrastructure code (CLAUDE.md)");

    /** Money and quantities are BigDecimal, never floating point (ADR-0006). */
    public static final ArchRule NO_FLOATING_POINT_IN_DOMAIN = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..domain..")
            .should().haveRawType(double.class)
            .orShould().haveRawType(float.class)
            .orShould().haveRawType(Double.class)
            .orShould().haveRawType(Float.class)
            .allowEmptyShould(true)
            .because("amounts and quantities use BigDecimal (ADR-0006)");

    /** Controllers live in the api package. */
    public static final ArchRule CONTROLLERS_IN_API = classes()
            .that().areAnnotatedWith(RestController.class)
            .should().resideInAPackage("..api..")
            .allowEmptyShould(true);

    /** The API never exposes JPA entities (no mass assignment, CLAUDE.md rule 5). */
    public static final ArchRule NO_ENTITIES_IN_API = noClasses()
            .that().resideInAPackage("..api..")
            .should().dependOnClassesThat().areAnnotatedWith(Entity.class)
            .allowEmptyShould(true)
            .because("controllers work with DTOs only, never JPA entities");

    /** Authorization checks permissions through the authz bean, never role names (rule 4). */
    public static final ArchRule PERMISSION_CHECKS_ONLY = methods()
            .that().areAnnotatedWith(PreAuthorize.class)
            .should(usePermissionChecks())
            .allowEmptyShould(true);

    public static final ArchRule ALL = com.tngtech.archunit.lang.CompositeArchRule
            .of(NO_FIELD_INJECTION)
            .and(DOMAIN_IS_INDEPENDENT)
            .and(NO_FLOATING_POINT_IN_DOMAIN)
            .and(CONTROLLERS_IN_API)
            .and(NO_ENTITIES_IN_API)
            .and(PERMISSION_CHECKS_ONLY);

    private FurniStoreArchitectureRules() {
    }

    private static ArchCondition<JavaMethod> usePermissionChecks() {
        return new ArchCondition<>("use @authz permission checks, not role checks") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                String expression = method.getAnnotationOfType(PreAuthorize.class).value().trim();
                boolean ok = expression.startsWith("@authz.") && !expression.contains("hasRole")
                        && !expression.contains("hasAuthority") && !expression.contains("hasAnyRole");
                events.add(new SimpleConditionEvent(method, ok,
                        method.getFullName() + " uses @PreAuthorize(\"" + expression + "\")"));
            }
        };
    }
}
