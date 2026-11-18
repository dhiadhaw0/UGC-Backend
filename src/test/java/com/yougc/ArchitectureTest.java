package com.yougc;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import jakarta.persistence.Entity;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.stream.Stream;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Règles d'architecture du monolithe modulaire (spec sections 7 et 11) :
 * isolation des modules, pas d'entité dans les contrôleurs, couches, pas de Lombok.
 */
class ArchitectureTest {

    /** Les 16 modules de la spec (M01..M16) + user, review, ai, campaign déclarés en section 7. */
    static final List<String> MODULES = List.of(
            "auth", "user", "profile", "catalog", "budget", "brief", "matching", "campaign", "booking",
            "chat", "payment", "delivery", "ugc", "analytics", "logistics", "notification", "review",
            "admin", "ai");

    static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.yougc");
    }

    /**
     * Règle 1 : un module ne lit jamais les repositories (ni les entités du domaine) d'un autre module ;
     * il passe par un service ou un événement.
     */
    @TestFactory
    Stream<DynamicTest> modulesNeverAccessAnotherModulesRepositoriesOrDomain() {
        return MODULES.stream().map(module -> DynamicTest.dynamicTest("module " + module + " is isolated", () -> {
            String[] foreign = MODULES.stream()
                    .filter(other -> !other.equals(module))
                    .flatMap(other -> Stream.of("com.yougc." + other + ".repository..", "com.yougc." + other + ".domain.."))
                    .toArray(String[]::new);
            noClasses().that().resideInAPackage("com.yougc." + module + "..")
                    .should().dependOnClassesThat().resideInAnyPackage(foreign)
                    .because("un module ne dépend que des services et des événements des autres modules")
                    .check(classes);
        }));
    }

    @Test
    void controllersAndDtosNeverExposeJpaEntities() {
        noClasses().that().resideInAPackage("..web..")
                .should().dependOnClassesThat().areAnnotatedWith(Entity.class)
                .because("jamais d'entité JPA dans une réponse d'API : DTO en record + MapStruct")
                .check(classes);
    }

    @Test
    void domainDoesNotDependOnUpperLayers() {
        noClasses().that().resideInAPackage("..domain..")
                .should().dependOnClassesThat().resideInAnyPackage("..web..", "..service..", "..repository..")
                .check(classes);
    }

    @Test
    void repositoriesDoNotDependOnServicesOrWeb() {
        noClasses().that().resideInAPackage("..repository..")
                .should().dependOnClassesThat().resideInAnyPackage("..web..", "..service..")
                .check(classes);
    }

    @Test
    void servicesDoNotDependOnWeb() {
        noClasses().that().resideInAPackage("..service..")
                .should().dependOnClassesThat().resideInAPackage("..web..")
                .check(classes);
    }

    @Test
    void lombokIsForbidden() {
        noClasses().should().dependOnClassesThat().resideInAPackage("lombok..")
                .because("Lombok interdit : records et constructeurs")
                .check(classes);
    }

    @Test
    void controllersLiveInWebPackages() {
        classes().that().areAnnotatedWith(org.springframework.web.bind.annotation.RestController.class)
                .should().resideInAPackage("..web..")
                .check(classes);
    }

    @Test
    void noFieldInjection() {
        noClasses().should().dependOnClassesThat().areAssignableTo(
                        org.springframework.beans.factory.annotation.Autowired.class)
                .because("injection par constructeur uniquement")
                .check(classes);
    }
}
