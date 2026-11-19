package com.yougc;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import jakarta.persistence.Entity;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

/**
 * Règles d'architecture : structure en couches par type technique
 * (controller, service, repository, entity, dto, config, security, exception...).
 */
class ArchitectureTest {

    static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.yougc");
    }

    @Test
    void layersAreRespected() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
                .layer("Controller").definedBy("com.yougc.controller..")
                .layer("Service").definedBy("com.yougc.service..")
                .layer("Repository").definedBy("com.yougc.repository..")
                .layer("Entity").definedBy("com.yougc.entity..")
                .layer("Listener").definedBy("com.yougc.listener..")
                .whereLayer("Controller").mayNotBeAccessedByAnyLayer()
                .whereLayer("Listener").mayNotBeAccessedByAnyLayer()
                .whereLayer("Service").mayOnlyBeAccessedByLayers("Controller", "Listener")
                .whereLayer("Repository").mayOnlyBeAccessedByLayers("Service", "Listener")
                .check(classes);
    }

    @Test
    void controllersNeverExposeEntitiesOrTouchRepositories() {
        noClasses().that().resideInAPackage("..controller..")
                .should().dependOnClassesThat().areAnnotatedWith(Entity.class)
                .orShould().dependOnClassesThat().resideInAPackage("..repository..")
                .because("jamais d'entité JPA dans une réponse d'API : DTO en record + MapStruct ; "
                        + "un contrôleur passe toujours par un service")
                .check(classes);
    }

    @Test
    void dtosNeverDependOnEntities() {
        noClasses().that().resideInAPackage("..dto..")
                .should().dependOnClassesThat().areAnnotatedWith(Entity.class)
                .check(classes);
    }

    @Test
    void entitiesDoNotDependOnUpperLayers() {
        noClasses().that().resideInAPackage("..entity..")
                .should().dependOnClassesThat().resideInAnyPackage("..controller..", "..service..", "..repository..", "..dto..")
                .check(classes);
    }

    @Test
    void repositoriesDoNotDependOnServicesOrControllers() {
        noClasses().that().resideInAPackage("..repository..")
                .should().dependOnClassesThat().resideInAnyPackage("..controller..", "..service..")
                .check(classes);
    }

    @Test
    void servicesDoNotDependOnControllers() {
        noClasses().that().resideInAPackage("..service..")
                .should().dependOnClassesThat().resideInAPackage("..controller..")
                .check(classes);
    }

    @Test
    void jpaEntitiesLiveInEntityPackage() {
        classes().that().areAnnotatedWith(Entity.class)
                .should().resideInAPackage("..entity..")
                .check(classes);
    }

    @Test
    void controllersLiveInControllerPackage() {
        classes().that().areAnnotatedWith(org.springframework.web.bind.annotation.RestController.class)
                .should().resideInAPackage("..controller..")
                .check(classes);
    }

    @Test
    void repositoriesLiveInRepositoryPackage() {
        classes().that().areAssignableTo(org.springframework.data.repository.Repository.class)
                .should().resideInAPackage("..repository..")
                .check(classes);
    }

    @Test
    void lombokIsForbidden() {
        noClasses().should().dependOnClassesThat().resideInAPackage("lombok..")
                .because("Lombok interdit : records et constructeurs")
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
