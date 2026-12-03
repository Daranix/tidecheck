package io.tidecheck;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import io.tidecheck.registry.RegistryAdapter;

/**
 * Guards the module boundaries that the package layout promises.
 *
 * <p>These rules encode the current, intentional layering: {@code domain} is the bottom of the
 * graph, {@code scanner} is a low-level adapter over external processes, {@code mcp} is a leaf
 * consumed only through its own package, and every registry adapter implements the strategy.
 */
@AnalyzeClasses(packages = "io.tidecheck", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule domain_is_independent =
            noClasses()
                    .that().resideInAPackage("io.tidecheck.domain..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "io.tidecheck.ai..",
                            "io.tidecheck.api..",
                            "io.tidecheck.codeanalysis..",
                            "io.tidecheck.crypto..",
                            "io.tidecheck.dashboard..",
                            "io.tidecheck.datasource..",
                            "io.tidecheck.image..",
                            "io.tidecheck.mapper..",
                            "io.tidecheck.mcp..",
                            "io.tidecheck.registry..",
                            "io.tidecheck.scan..",
                            "io.tidecheck.scanner..",
                            "io.tidecheck.security..",
                            "io.tidecheck.settings..",
                            "io.tidecheck.triage..",
                            "io.tidecheck.web..");

    @ArchTest
    static final ArchRule mcp_is_a_leaf =
            noClasses()
                    .that().resideOutsideOfPackage("io.tidecheck.mcp..")
                    .should().dependOnClassesThat().resideInAPackage("io.tidecheck.mcp..");

    @ArchTest
    static final ArchRule scanner_stays_low_level =
            noClasses()
                    .that().resideInAPackage("io.tidecheck.scanner..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "io.tidecheck.api..",
                            "io.tidecheck.mcp..",
                            "io.tidecheck.registry..",
                            "io.tidecheck.scan..",
                            "io.tidecheck.security..");

    @ArchTest
    static final ArchRule registry_adapters_implement_the_strategy =
            classes()
                    .that().resideInAPackage("io.tidecheck.registry..")
                    .and().haveSimpleNameEndingWith("Adapter")
                    .and().areNotInterfaces()
                    .should().beAssignableTo(RegistryAdapter.class);
}
