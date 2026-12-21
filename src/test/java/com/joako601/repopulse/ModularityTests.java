package com.joako601.repopulse;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/**
 * Enforces the module boundaries: no cycles, no access to another module's internal packages and
 * only the dependencies each module declares in its {@code package-info.java}. CI runs this first.
 */
class ModularityTests {

    private static final ApplicationModules MODULES = ApplicationModules.of(RepoPulseApplication.class);

    @Test
    void detectsExpectedModules() {
        assertThat(MODULES.stream().map(ApplicationModule::getIdentifier).map(Object::toString))
                .containsExactlyInAnyOrder("shared", "ingestion", "github", "labeling", "metrics", "changelog", "health");
    }

    @Test
    void verifiesModularStructure() {
        MODULES.verify();
    }

    @Test
    void writesModuleDocumentation() {
        // Generates C4/PlantUML diagrams and module canvases into build/spring-modulith-docs.
        new Documenter(MODULES)
                .writeModulesAsPlantUml()
                .writeIndividualModulesAsPlantUml()
                .writeModuleCanvases();
    }
}
