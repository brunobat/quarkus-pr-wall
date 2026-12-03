package io.quarkus.prreview.report.summary;

import java.util.ArrayList;
import java.util.List;

import io.quarkus.prreview.classification.jev.model.CheckResult;
import io.quarkus.prreview.classification.jev.model.Classification;
import io.quarkus.prreview.classification.jev.model.QuestionResult;
import io.quarkus.prreview.report.AnswerFormat;

/**
 * The fixed summary used when Claude gives none: every question's answer by its label, in the order the checks asked,
 * without the check's name (labels are unique across checks), e.g. {@code jev classification: api 0.04; spi 0.03;
 * config 0.12; observable-behaviour 0.71; dependencies 0.02; tooling 0.05; consumers every-application 0.64;
 * behaviour 0.88; tests-changed 0.08; reach none 0.83; assert nothing-executed 0.88.}
 */
public final class FallbackSummary {

    private FallbackSummary() {
    }

    public static Summary of(Classification classification) {
        List<String> parts = new ArrayList<>();
        for (CheckResult check : classification.checks()) {
            for (QuestionResult question : check.questions()) {
                parts.add(question.label() + " " + AnswerFormat.shortAnswer(question.answer()));
            }
        }
        return new Summary("jev classification: " + String.join("; ", parts) + ".", null);
    }
}
