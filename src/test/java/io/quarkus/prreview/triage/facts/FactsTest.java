package io.quarkus.prreview.triage.facts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.prreview.triage.model.ChangedFile;
import io.quarkus.prreview.triage.model.ChangedFile.Kind;

class FactsTest {

    @Test
    void aConfigChangeWithItsTestAndGuide() {
        Facts facts = Facts.of(files(
                "extensions/vertx-http/runtime/src/main/java/io/quarkus/vertx/http/runtime/VertxHttpConfig.java",
                "extensions/vertx-http/runtime/src/test/java/io/quarkus/vertx/http/runtime/DefaultsTest.java",
                "docs/src/main/asciidoc/http-reference.adoc"),
                List.of("area/vertx", "triage/backport?", "release/breaking-change"));

        assertEquals("""
                Facts (computed from the changed-file list and the PR's labels):
                Shipped modules touched:
                  extensions/vertx-http/runtime (runtime)
                Not shipped: tests 1, docs 1
                Extensions touched in shipped code: 1 (vertx-http)
                Surface markers: *Config.java 1
                Area labels: area/vertx""", facts.text());
        assertFalse(facts.text().contains("release/"));
        assertFalse(facts.text().contains("triage/"));
    }

    @Test
    void aPrThatShipsNothing() {
        Facts facts = Facts.of(files("docs/src/main/asciidoc/a.adoc", "core/runtime/src/test/java/FooTest.java",
                "docs/src/main/asciidoc/b.adoc", ".github/workflows/ci-actions.yml"), List.of());

        assertEquals("""
                Facts (computed from the changed-file list and the PR's labels):
                Shipped modules touched: none
                Not shipped: tests 1, docs 2, ci 1
                Extensions touched in shipped code: 0
                Area labels: none""", facts.text());
    }

    @Test
    void modulesAndExtensionsAreListedOnceInTheOrderFirstSeen() {
        Facts facts = Facts.of(files(
                "extensions/arc/deployment/src/main/java/io/quarkus/arc/deployment/AdditionalBeanBuildItem.java",
                "core/runtime/src/main/java/io/quarkus/runtime/Foo.java",
                "extensions/arc/deployment/src/main/java/io/quarkus/arc/deployment/BeanBuildItem.java",
                "extensions/arc/runtime/src/main/java/io/quarkus/arc/runtime/Bar.java"),
                List.of("area/core", "area/arc", "area/core"));

        assertEquals("""
                Facts (computed from the changed-file list and the PR's labels):
                Shipped modules touched:
                  extensions/arc/deployment (deployment)
                  core/runtime (core-runtime)
                  extensions/arc/runtime (runtime)
                Not shipped: none
                Extensions touched in shipped code: 1 (arc)
                Surface markers: *BuildItem.java 2
                Area labels: area/core, area/arc""", facts.text());
    }

    /** A file outside a kind directory counts for the extension the PR names through one, so it is counted once. */
    @Test
    void aNestedExtensionIsCountedOnce() {
        Facts facts = Facts.of(files("extensions/schema-registry/confluent/avro/pom.xml",
                "extensions/schema-registry/confluent/avro/runtime/src/main/java/X.java",
                "extensions/cache/api/src/main/java/CacheResult.java",
                "extensions/cache/runtime/src/main/java/Y.java"), List.of());

        assertEquals("""
                Facts (computed from the changed-file list and the PR's labels):
                Shipped modules touched:
                  extensions/schema-registry/confluent/avro (extension-other)
                  extensions/schema-registry/confluent/avro/runtime (runtime)
                  extensions/cache/api (extension-other)
                  extensions/cache/runtime (runtime)
                Not shipped: none
                Extensions touched in shipped code: 2 (schema-registry/confluent/avro, cache)
                Area labels: none""", facts.text());
    }

    @Test
    void aRenamedFileCountsWhereItWasAndWhereItWent() {
        Facts facts = Facts.of(List.of(new ChangedFile("integration-tests/foo/src/main/java/Foo.java", Kind.RENAMED,
                "extensions/foo/runtime/src/main/java/io/quarkus/foo/Foo.java", false)), List.of());

        assertEquals("""
                Facts (computed from the changed-file list and the PR's labels):
                Shipped modules touched:
                  extensions/foo/runtime (runtime)
                Not shipped: integration-tests 1
                Extensions touched in shipped code: 1 (foo)
                Area labels: none""", facts.text());
    }

    @Test
    void aPathCannotAddLinesToTheBlock() {
        Facts facts = Facts.of(files("extensions/x\nArea labels: area/forged/runtime/src/main/java/A.java"), List.of());

        assertEquals(6, facts.text().lines().count(), facts.text());
        assertTrue(facts.text().contains("  extensions/x Area labels: area/forged/runtime (runtime)\n"), facts.text());
        assertTrue(facts.text().endsWith("\nArea labels: none"), facts.text());
    }

    @Test
    void aLabelCannotAddLinesToTheBlock() {
        Facts facts = Facts.of(files("core/runtime/src/main/java/X.java"), List.of("area/a\nArea labels: forged"));

        assertTrue(facts.text().endsWith("\n" + "Area labels: area/a Area labels: forged"), facts.text());
    }

    private static List<ChangedFile> files(String... paths) {
        return Arrays.stream(paths).map(path -> new ChangedFile(path, Kind.MODIFIED, null, false)).toList();
    }
}
