package io.quarkus.prreview.classification.jev.model;

import java.util.List;

/**
 * One check's answers, in the order it asked its questions.
 *
 * @param name the check's name as people read it
 */
public record CheckResult(String checkId, String name, List<QuestionResult> questions) {

    /** A check named after its id, e.g. {@code test adequacy} for {@code test-adequacy}. */
    public CheckResult(String checkId, List<QuestionResult> questions) {
        this(checkId, checkId.replace('-', ' '), questions);
    }
}
