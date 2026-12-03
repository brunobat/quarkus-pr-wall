package io.quarkus.prreview.triage.model;

import java.util.List;

import io.quarkus.prreview.triage.facts.Facts;

/** What the classification checks see about one PR: its data, the files it changes, and the facts read from both. */
public record PrContext(PullRequest pullRequest, List<ChangedFile> changedFiles, Facts facts) {

    /** The context with its facts computed from {@code changedFiles} and the PR's labels. */
    public PrContext(PullRequest pullRequest, List<ChangedFile> changedFiles) {
        this(pullRequest, changedFiles, Facts.of(changedFiles, pullRequest.labels()));
    }
}
