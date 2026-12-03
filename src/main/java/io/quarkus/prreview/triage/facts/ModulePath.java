package io.quarkus.prreview.triage.facts;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Where a changed path sits in the quarkusio/quarkus layout: the module it belongs to and that module's kind, or the
 * category of a path that is not shipped. Read from the path alone, never from file contents, and the first matching
 * rule wins. A fact for {@code jev}, never a judgement: nothing here filters or ranks a PR.
 */
public final class ModulePath {

    /** The module directories an extension splits into, per the project's module conventions. */
    static final Set<String> EXTENSION_KINDS = Set.of("runtime", "runtime-api", "deployment", "deployment-spi", "spi",
            "runtime-spi", "runtime-dev", "codestarts", "cli");

    /** Source sets that hold only tests, besides {@code src/test}: Maven invoker, Gradle functional and fixtures. */
    static final List<String> TEST_SOURCE_SETS = List.of("/src/test/", "/src/it/", "/src/functionalTest/",
            "/src/integrationTest/", "/src/testFixtures/");

    /**
     * One path's place.
     *
     * @param module the module the path belongs to, or {@code null} when it is not shipped
     * @param kind the module's kind, or for a path not shipped its category: {@code tests},
     *        {@code integration-tests}, {@code docs}, {@code ci}, {@code repository-build} or {@code other}
     * @param extension the extension's name (the path between {@code extensions/} and its kind directory) when the
     *        module belongs to one, otherwise {@code null}; for a path under {@code extensions/} outside any kind
     *        directory, the first directory, which {@link Facts} may replace with an extension the same PR names
     *        through a kind directory
     */
    public record Place(String module, String kind, String extension) {

        public boolean shipped() {
            return module != null;
        }

        static Place notShipped(String category) {
            return new Place(null, category, null);
        }
    }

    private ModulePath() {
    }

    public static Place of(String path) {
        String slashed = "/" + path;
        if (TEST_SOURCE_SETS.stream().anyMatch(slashed::contains)) {
            return Place.notShipped("tests");
        }
        if (slashed.contains("/integration-tests/")) {
            return Place.notShipped("integration-tests");
        }
        List<String> segments = Arrays.asList(path.split("/"));
        List<String> folders = foldersAboveSrc(segments);
        if (folders.contains("tests") || path.startsWith("core/test-extension/")) {
            return Place.notShipped("tests");
        }
        if ((path.endsWith(".md") || path.endsWith(".adoc")) && !segments.contains("src")) {
            return Place.notShipped("docs");
        }
        String top = segments.get(0);
        boolean atRoot = segments.size() == 1;
        if (atRoot) {
            if (top.startsWith("mvnw") || top.equals("pom.xml")) {
                return Place.notShipped("repository-build");
            }
            return Place.notShipped("other");
        }
        return switch (top) {
            case "extensions" -> extension(segments);
            case "core" -> core(segments);
            case "independent-projects" -> new Place(twoLevels(segments), "independent-project", null);
            case "bom" -> new Place(twoLevels(segments), "bom", null);
            case "build-parent" -> new Place("build-parent", "build-parent", null);
            case "devtools" -> new Place(twoLevels(segments), "devtools", null);
            case "test-framework" -> new Place(twoLevels(segments), "test-framework", null);
            case "relocations" -> new Place(twoLevels(segments), "relocations", null);
            case "tcks" -> Place.notShipped("tests");
            case "docs", "adr" -> Place.notShipped("docs");
            case ".github" -> Place.notShipped("ci");
            case ".mvn" -> Place.notShipped("repository-build");
            default -> Place.notShipped("other");
        };
    }

    /** The extension's kind directory is the first one from the set, looked for only above any {@code src}. */
    private static Place extension(List<String> segments) {
        for (int i = 2; i < segments.size() - 1; i++) {
            String segment = segments.get(i);
            if (segment.equals("src")) {
                break;
            }
            if (EXTENSION_KINDS.contains(segment)) {
                String name = String.join("/", segments.subList(1, i));
                return new Place("extensions/" + name + "/" + segment, segment, name);
            }
        }
        if (segments.size() <= 2) {
            return new Place("extensions", "extension-other", null);
        }
        String module = String.join("/", foldersAboveSrc(segments));
        return new Place(module, "extension-other", segments.get(1));
    }

    /** The directories of a path down to, not including, its first {@code src} directory or its file name. */
    private static List<String> foldersAboveSrc(List<String> segments) {
        int end = segments.indexOf("src");
        return segments.subList(0, end < 0 ? segments.size() - 1 : end);
    }

    private static Place core(List<String> segments) {
        if (segments.size() == 2) {
            return new Place("core", "core-other", null);
        }
        String module = segments.get(1);
        String kind = switch (module) {
            case "runtime" -> "core-runtime";
            case "deployment" -> "core-deployment";
            default -> "core-other";
        };
        return new Place("core/" + module, kind, null);
    }

    /** {@code <top>/<m>} for a path inside a sub-directory, {@code <top>} for a file directly under it. */
    private static String twoLevels(List<String> segments) {
        return segments.size() > 2 ? segments.get(0) + "/" + segments.get(1) : segments.get(0);
    }

    /**
     * The surface markers a path matches, in a fixed order: names that hint at a consumer-facing surface. Only file
     * names are read, never contents.
     */
    public static List<String> markers(String path) {
        String file = path.substring(path.lastIndexOf('/') + 1);
        String slashed = "/" + path;
        List<String> found = new ArrayList<>();
        if (file.endsWith("BuildItem.java")) {
            found.add("*BuildItem.java");
        }
        if (file.endsWith("Config.java")) {
            found.add("*Config.java");
        }
        if (path.endsWith("META-INF/quarkus-extension.yaml")) {
            found.add("META-INF/quarkus-extension.yaml");
        }
        if (path.equals("bom/application/pom.xml")) {
            found.add("bom/application/pom.xml");
        }
        if (slashed.contains("/relocations/")) {
            found.add("relocations/");
        }
        if (slashed.contains("/internal/") || slashed.contains("/impl/")) {
            found.add("internal or impl package");
        }
        if (slashed.contains("/graal/")) {
            found.add("graal/ (native-image substitutions)");
        }
        if (slashed.contains("/codestarts/")) {
            found.add("codestarts/");
        }
        if (path.startsWith("devtools/maven/") || path.startsWith("devtools/gradle/")) {
            found.add("devtools/maven or devtools/gradle");
        }
        return found;
    }
}
