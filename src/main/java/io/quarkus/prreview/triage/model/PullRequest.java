package io.quarkus.prreview.triage.model;

import java.util.List;

/**
 * A pull request as fetched from GitHub: its metadata plus the unified diff.
 *
 * @param draft whether GitHub marks the PR as a draft
 * @param labels the names of the PR's labels, in GitHub's order; empty when it has none
 */
public record PullRequest(int number, String title, String url, String state, boolean draft, String diff,
        List<String> labels) {

    public PullRequest {
        labels = labels == null ? List.of() : List.copyOf(labels);
    }

    /** A PR with no labels. */
    public PullRequest(int number, String title, String url, String state, boolean draft, String diff) {
        this(number, title, url, state, draft, diff, List.of());
    }
}
