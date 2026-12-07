package io.tidecheck;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import io.tidecheck.feature.registry.ports.out.RegistryAdapter;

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
                            "io.tidecheck.feature..",
                            "io.tidecheck.api..",
                            "io.tidecheck.crypto..",
                            "io.tidecheck.datasource..",
                            "io.tidecheck.mapper..",
                            "io.tidecheck.web..");
    @ArchTest
    static final ArchRule mcp_is_a_leaf =
            noClasses()
                    .that().resideOutsideOfPackages("io.tidecheck.mcp..", "..adapters.in..")
                    .should().dependOnClassesThat().resideInAPackage("io.tidecheck.mcp..");

    @ArchTest
    static final ArchRule scanner_stays_low_level =
            noClasses()
                    .that().resideInAPackage("io.tidecheck.feature.scanning.adapters.out..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "io.tidecheck.api..",
                            "io.tidecheck.feature.auth..",
                            "io.tidecheck.feature.mcp..",
                            "io.tidecheck.feature.registry..",
                            "io.tidecheck.feature.scheduling..");

    @ArchTest
    static final ArchRule registry_adapters_implement_the_strategy =
            classes()
                    .that().resideInAPackage("io.tidecheck.feature.registry.adapters.out..")
                    .and().haveSimpleNameEndingWith("Adapter")
                    .and().areNotInterfaces()
                    .should().beAssignableTo(RegistryAdapter.class);

    @ArchTest
    static final ArchRule feature_domain_is_isolated =
            noClasses()
                    .that().resideInAPackage("io.tidecheck.feature..domain..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "io.tidecheck.feature..adapters..",
                            "io.tidecheck.feature..application..",
                            "io.tidecheck.feature..ports..");

    @ArchTest
    static final ArchRule feature_application_does_not_depend_on_adapters =
            noClasses()
                    .that().resideInAPackage("io.tidecheck.feature..application..")
                    .should().dependOnClassesThat().resideInAPackage("io.tidecheck.feature..adapters..");

    @ArchTest
    static final ArchRule feature_inbound_adapters_do_not_depend_on_outbound_adapters =
            noClasses()
                    .that().resideInAPackage("io.tidecheck.feature..adapters.in..")
                    .should().dependOnClassesThat().resideInAPackage("io.tidecheck.feature..adapters.out..");
}
