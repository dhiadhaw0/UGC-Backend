package com.yougc;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static org.assertj.core.api.Assertions.assertThat;

/** Avec plusieurs instances, une tâche planifiée sans verrou distribué s'exécuterait plusieurs fois (offres en double...). */
class SchedulerLockTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("com.yougc");

    @Test
    void everyScheduledMethodIsProtectedByADistributedLock() {
        methods().that().areAnnotatedWith(Scheduled.class).should().beAnnotatedWith(SchedulerLock.class)
                .because("sans verrou, chaque instance exécuterait la tâche").check(CLASSES);
    }

    @Test
    void lockNamesAreUniqueAndSane() {
        List<JavaMethod> jobs = CLASSES.stream().flatMap(c -> c.getMethods().stream())
                .filter(m -> m.isAnnotatedWith(SchedulerLock.class)).toList();
        assertThat(jobs).hasSizeGreaterThanOrEqualTo(10);
        Set<String> names = new HashSet<>();
        for (JavaMethod m : jobs) {
            String name = m.reflect().getAnnotation(SchedulerLock.class).name();
            assertThat(name).as(m.getFullName()).isNotBlank().hasSizeLessThanOrEqualTo(64);
            assertThat(names.add(name)).as("duplicate lock name " + name).isTrue();
        }
    }
}
