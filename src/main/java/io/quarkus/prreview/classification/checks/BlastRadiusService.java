package io.quarkus.prreview.classification.checks;

import jakarta.enterprise.context.ApplicationScoped;

import dev.langchain4j.model.decision.request.ChoiceQuestion;
import dev.langchain4j.model.decision.request.YesNoQuestion;
import io.quarkus.prreview.triage.model.PrContext;

/**
 * Triage-stage blast radius: what the PR changes for the code's consumers (other modules and extensions, external
 * extensions, and user applications) and how far among them it reaches. Six yes/no questions, one per kind of
 * consumer-facing surface, so a PR that changes several gets several yeses, and one choice question for the radius.
 * Each asks whether a surface changes, never whether the change breaks anyone. All seven are asked for every PR, and
 * their answers are never combined.
 */
@ApplicationScoped
public class BlastRadiusService implements ClassificationCheck {

    public static final YesNoQuestion API = YesNoQuestion.builder()
            .text("Does this PR change the Java API that Quarkus applications use?")
            .yesWhen("it adds, changes, removes or deprecates public types, methods, fields or annotations that"
                    + " application code calls, injects or annotates with, in runtime or runtime-api code outside"
                    + " internal and impl packages")
            .noWhen("it changes only internal or impl code, build-time code, what other extensions build on,"
                    + " configuration properties, tests or documentation")
            .build();

    public static final YesNoQuestion SPI = YesNoQuestion.builder()
            .text("Does this PR change what other extensions build on?")
            .yesWhen("it adds, changes, removes or deprecates build items, types in spi, deployment-spi or runtime-spi"
                    + " modules, or public types other extensions implement, extend or consume, wherever they live"
                    + " (older extensions keep public build items in deployment packages)")
            .noWhen("it changes only code no other extension uses, application-facing API, tests or documentation")
            .build();

    public static final YesNoQuestion CONFIG = YesNoQuestion.builder()
            .text("Does this PR change the configuration properties users set?")
            .yesWhen("it adds, renames, removes, relocates or deprecates a configuration property, or changes its"
                    + " type, allowed values, default, or whether it is fixed at build time")
            .noWhen("it declares and changes no property, including code that only reads existing properties")
            .build();

    public static final YesNoQuestion OBSERVABLE_BEHAVIOUR = YesNoQuestion.builder()
            .text("Does this PR change what Quarkus does for an application whose own code and configuration stay the"
                    + " same?")
            .yesWhen("an unchanged application would see a difference after upgrading: different responses, status"
                    + " codes, output, warnings or failures, generated code, beans kept or removed, native-image"
                    + " registration, or a changed default")
            .noWhen("the change is an internal refactor or a pure performance change, or touches only tests,"
                    + " documentation, or a dependency version with no Quarkus code change")
            .build();

    public static final YesNoQuestion DEPENDENCIES = YesNoQuestion.builder()
            .text("Does this PR change what ends up on the classpath of Quarkus applications or extensions?")
            .yesWhen("it changes a managed version in the BOM, adds, removes, relocates or makes optional a shipped"
                    + " artifact, or changes the dependencies between extensions")
            .noWhen("it changes no dependency, or only test-scoped or repository-build dependencies that are not"
                    + " shipped")
            .build();

    public static final YesNoQuestion TOOLING = YesNoQuestion.builder()
            .text("Does this PR change how users build, develop or package their applications?")
            .yesWhen("it changes the Maven or Gradle plugins, the CLI, minimum Java, Maven or Gradle versions,"
                    + " packaging output, dev mode, Dev UI, Dev Services or project templates (codestarts)")
            .noWhen("it changes only what the application does at runtime, or only the Quarkus repository's own build"
                    + " and CI")
            .build();

    public static final ChoiceQuestion RADIUS = ChoiceQuestion.builder()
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
        return "blast-radius";
    }

    @Override
    public void ask(PrContext pr, CheckQuestions questions) {
        questions.yesNo("api", "api", API);
        questions.yesNo("spi", "spi", SPI);
        questions.yesNo("config", "config", CONFIG);
        questions.yesNo("observable-behaviour", "observable-behaviour", OBSERVABLE_BEHAVIOUR);
        questions.yesNo("dependencies", "dependencies", DEPENDENCIES);
        questions.yesNo("tooling", "tooling", TOOLING);
        questions.choice("radius", "radius", RADIUS);
    }
}
