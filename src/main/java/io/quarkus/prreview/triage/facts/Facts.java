package io.quarkus.prreview.triage.facts;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.quarkus.prreview.triage.model.ChangedFile;
import io.quarkus.prreview.util.PlainText;

/**
 * What the app itself can tell about a PR from its changed-file list and labels, sent to {@code jev} with the diff:
 * the shipped modules touched and their kind, what else is touched, the extensions touched, file-name markers of
 * consumer-facing surfaces, and the {@code area/*} labels. Computed the same way every time; no judgement, score or
 * threshold. Labels other than {@code area/*} are never included. A renamed file counts at its old and its new path.
 * A path under {@code extensions/} outside any kind directory counts for the extension that another path of the same PR
 * names through a kind directory, when its directory is that extension's or inside it, so one extension is not counted
 * twice; otherwise for its first directory.
 * Every name taken from a path or a label is written on one line, so none can add a line to the block.
 *
 * @param text the block as sent, starting with its heading line and without a trailing line break
 */
public record Facts(String text) {

    static final String HEADING = "Facts (computed from the changed-file list and the PR's labels):";

    /** The order categories of paths that are not shipped are listed in. */
    static final List<String> NOT_SHIPPED = List.of("tests", "integration-tests", "docs", "ci", "repository-build",
            "other");

    static final String AREA_PREFIX = "area/";

    public static Facts of(List<ChangedFile> files, List<String> labels) {
        Map<String, String> modules = new LinkedHashMap<>();
        Map<String, Integer> notShipped = new LinkedHashMap<>();
        Set<String> extensions = new LinkedHashSet<>();
        Map<String, Integer> markers = new LinkedHashMap<>();
        List<String> paths = paths(files);
        List<String> named = paths.stream().map(ModulePath::of)
                .filter(place -> ModulePath.EXTENSION_KINDS.contains(place.kind())).map(ModulePath.Place::extension)
                .toList();
        for (String path : paths) {
            ModulePath.Place place = ModulePath.of(path);
            if (!place.shipped()) {
                notShipped.merge(place.kind(), 1, Integer::sum);
                continue;
            }
            modules.putIfAbsent(PlainText.oneLine(place.module()), place.kind());
            if (place.extension() != null) {
                extensions.add(PlainText.oneLine(extension(place, named)));
            }
            ModulePath.markers(path).forEach(marker -> markers.merge(marker, 1, Integer::sum));
        }

        List<String> lines = new ArrayList<>();
        lines.add(HEADING);
        if (modules.isEmpty()) {
            lines.add("Shipped modules touched: none");
        } else {
            lines.add("Shipped modules touched:");
            modules.forEach((module, kind) -> lines.add("  " + module + " (" + kind + ")"));
        }
        List<String> others = NOT_SHIPPED.stream().filter(notShipped::containsKey)
                .map(category -> category + " " + notShipped.get(category)).toList();
        lines.add("Not shipped: " + (others.isEmpty() ? "none" : String.join(", ", others)));
        lines.add("Extensions touched in shipped code: " + extensions.size()
                + (extensions.isEmpty() ? "" : " (" + String.join(", ", extensions) + ")"));
        if (!markers.isEmpty()) {
            lines.add("Surface markers: " + String.join(", ",
                    markers.entrySet().stream().map(e -> e.getKey() + " " + e.getValue()).toList()));
        }
        List<String> areas = labels.stream().filter(label -> label.startsWith(AREA_PREFIX)).map(PlainText::oneLine)
                .distinct().toList();
        lines.add("Area labels: " + (areas.isEmpty() ? "none" : String.join(", ", areas)));
        return new Facts(String.join("\n", lines));
    }

    /** The longest extension named through a kind directory whose directory holds the place, else its own name. */
    private static String extension(ModulePath.Place place, List<String> named) {
        if (!place.kind().equals("extension-other")) {
            return place.extension();
        }
        String folder = place.module().substring("extensions/".length());
        return named.stream().filter(name -> folder.equals(name) || folder.startsWith(name + "/"))
                .max(Comparator.comparingInt(String::length)).orElse(place.extension());
    }

    /** Every changed path; a renamed file's old path comes before its new one. */
    private static List<String> paths(List<ChangedFile> files) {
        List<String> paths = new ArrayList<>();
        for (ChangedFile file : files) {
            if (file.kind() == ChangedFile.Kind.RENAMED && file.oldPath() != null) {
                paths.add(file.oldPath());
            }
            paths.add(file.path());
        }
        return paths;
    }
}
