package io.quarkus.prreview.classification.checks;

import jakarta.enterprise.context.ApplicationScoped;

import dev.langchain4j.model.decision.request.ChoiceQuestion;
import io.quarkus.prreview.triage.model.PrContext;

/**
 * Triage-stage blast radius, reach: how far among the code's consumers what the PR changes reaches, measured by who can
 * receive it, not by where the files are. One choice question for the whole PR. What the PR changes is
 * {@link BlastRadiusKindService}'s question. Its label, {@code consumers}, differs from test adequacy's {@code reach}, so
 * the two answers can be told apart wherever answers are listed without their check.
 */
@ApplicationScoped
public class BlastRadiusReachService implements ClassificationCheck {

    public static final ChoiceQuestion CONSUMERS = ChoiceQuestion.builder()
            .text("Which Quarkus consumers can receive what this PR changes? Count whose applications or extension"
                    + " builds can receive the change; a condition such as native-only, one operating system, dev mode"
                    + " only, or an opt-in setting does not lower the level.")
            .option("none", "No consumer, in or outside the Quarkus repository, gets anything different: only tests,"
                    + " documentation, CI, or internal refactoring with no observable effect.")
            .option("one-extension", "Only applications or extensions that use one extension, or one independent"
                    + " project such as Qute.")
            .option("several-extensions", "Users of more than one extension, but not every application; for example"
                    + " a shared module such as vertx-http or jackson, or an SPI used by several extensions.")
            .option("every-application", "Every Quarkus application or extension build; for example core runtime or"
                    + " deployment, ArC, shared build steps, the build plugins, BOM-wide alignment, or minimum tool or"
                    + " Java versions.")
            .option("undetermined", "The diff and facts are not enough to tell how far the change reaches.")
            .build();

    @Override
    public String id() {
        return "blast-radius-reach";
    }

    @Override
    public String name() {
        return "blast radius - reach";
    }

    @Override
    public void ask(PrContext pr, CheckQuestions questions) {
        questions.choice("consumers", "consumers", CONSUMERS);
    }
}
