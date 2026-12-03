package io.quarkus.prreview.triage.facts;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.quarkus.prreview.triage.facts.ModulePath.Place;

class ModulePathTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource(nullValues = "-", value = {
            "extensions/funqy/funqy-knative-events/deployment/src/main/java/X.java, extensions/funqy/funqy-knative-events/deployment, deployment, funqy/funqy-knative-events",
            "extensions/arc/deployment/src/main/java/io/quarkus/arc/deployment/AdditionalBeanBuildItem.java, extensions/arc/deployment, deployment, arc",
            "extensions/schema-registry/confluent/avro/runtime/pom.xml, extensions/schema-registry/confluent/avro/runtime, runtime, schema-registry/confluent/avro",
            "extensions/vertx-http/runtime/src/main/java/io/quarkus/vertx/http/runtime/VertxHttpConfig.java, extensions/vertx-http/runtime, runtime, vertx-http",
            "extensions/foo/src/main/java/io/quarkus/foo/runtime/Foo.java, extensions/foo, extension-other, foo",
            "extensions/pom.xml, extensions, extension-other, -",
            "extensions/resteasy-reactive/rest/pom.xml, extensions/resteasy-reactive/rest, extension-other, resteasy-reactive",
            "extensions/cache/api/src/main/java/X.java, extensions/cache/api, extension-other, cache",
            "extensions/foo/runtime/src/main/resources/templates/README.md, extensions/foo/runtime, runtime, foo",
            "core/runtime/src/main/java/X.java, core/runtime, core-runtime, -",
            "core/deployment/src/main/java/X.java, core/deployment, core-deployment, -",
            "core/launcher/pom.xml, core/launcher, core-other, -",
            "independent-projects/arc/runtime/src/main/java/X.java, independent-projects/arc, independent-project, -",
            "bom/application/pom.xml, bom/application, bom, -",
            "build-parent/pom.xml, build-parent, build-parent, -",
            "devtools/cli/src/main/java/X.java, devtools/cli, devtools, -",
            "test-framework/junit/src/main/java/X.java, test-framework/junit, test-framework, -",
            "relocations/quarkus-foo/pom.xml, relocations/quarkus-foo, relocations, -",
    })
    void shippedPathsMapToTheirModuleAndKind(String path, String module, String kind, String extension) {
        assertEquals(new Place(module, kind, extension), ModulePath.of(path));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "extensions/vertx-http/runtime/src/test/java/XTest.java, tests",
            "core/deployment/src/test/resources/application.properties, tests",
            "integration-tests/foo/src/main/java/X.java, integration-tests",
            "extensions/foo/integration-tests/src/main/resources/application.properties, integration-tests",
            "tcks/microprofile-rest-client/pom.xml, tests",
            "devtools/gradle/gradle-model/src/testFixtures/java/io/quarkus/gradle/testing/X.java, tests",
            "independent-projects/enforcer-rules/src/it/smoketest/pom.xml, tests",
            "independent-projects/arc/tests/src/main/java/X.java, tests",
            "extensions/resteasy-reactive/rest-client-kotlin-serialization/tests/src/main/kotlin/X.kt, tests",
            "extensions/aesh/README.md, docs",
            "extensions/resteasy-reactive/rest/runtime/README.md, docs",
            "devtools/gradle/README.adoc, docs",
            ".agents/skills/writing-tests/SKILL.md, docs",
            "jakarta/transform.sh, other",
            ".gitignore, other",
            "LICENSE.txt, other",
            "docs/src/main/asciidoc/http-reference.adoc, docs",
            "adr/0009-extension-structure.adoc, docs",
            "README.md, docs",
            "CONTRIBUTING.adoc, docs",
            ".github/workflows/ci-actions.yml, ci",
            ".mvn/wrapper/maven-wrapper.properties, repository-build",
            "mvnw.cmd, repository-build",
            "pom.xml, repository-build",
    })
    void pathsNotShippedMapToTheirCategory(String path, String category) {
        Place place = ModulePath.of(path);

        assertEquals(Place.notShipped(category), place);
        assertEquals(false, place.shipped());
    }

    @Test
    void markersComeFromFileNamesInAFixedOrder() {
        assertEquals(List.of("*BuildItem.java"), ModulePath.markers(
                "extensions/arc/deployment/src/main/java/io/quarkus/arc/deployment/AdditionalBeanBuildItem.java"));
        assertEquals(List.of("*Config.java", "internal or impl package"),
                ModulePath.markers("extensions/foo/runtime/src/main/java/io/quarkus/foo/runtime/impl/FooConfig.java"));
        // Only names ending in Config: a configurator or a helper declares no property.
        assertEquals(List.of(),
                ModulePath.markers("extensions/arc/runtime/src/main/java/io/quarkus/arc/ArcConfigurator.java"));
        assertEquals(List.of(), ModulePath.markers("core/runtime/src/main/java/io/quarkus/runtime/ConfigUtil.java"));
        assertEquals(List.of("META-INF/quarkus-extension.yaml"),
                ModulePath.markers("extensions/foo/runtime/src/main/resources/META-INF/quarkus-extension.yaml"));
        assertEquals(List.of("bom/application/pom.xml"), ModulePath.markers("bom/application/pom.xml"));
        assertEquals(List.of("relocations/"), ModulePath.markers("relocations/quarkus-foo/pom.xml"));
        assertEquals(List.of("graal/ (native-image substitutions)"),
                ModulePath.markers("core/runtime/src/main/java/io/quarkus/runtime/graal/Target_X.java"));
        assertEquals(List.of("codestarts/"),
                ModulePath.markers("extensions/foo/codestarts/src/main/codestarts/quarkus/foo/codestart.yml"));
        assertEquals(List.of("devtools/maven or devtools/gradle"), ModulePath.markers("devtools/maven/pom.xml"));
        assertEquals(List.of(), ModulePath.markers("core/runtime/src/main/java/io/quarkus/runtime/Foo.java"));
    }
}
