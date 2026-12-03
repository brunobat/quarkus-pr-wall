package io.quarkus.prreview.classification.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.langchain4j.model.decision.request.ChoiceQuestion;
import dev.langchain4j.model.decision.request.YesNoQuestion;

/**
 * Pins the shape of the question set: the question ids, their labels and types in order, and the radius option ids,
 * which the rest of the app, the {@code jev} stub and the README rely on. The wording is left free, so it can be tried
 * against {@code jev} without changing this test; only that every text is present is checked.
 */
class BlastRadiusServiceTest {

    @Test
    void sevenQuestionsInOrder() {
        assertEquals("blast-radius", new BlastRadiusService().id());
        assertEquals(List.of("yes/no api api", "yes/no spi spi", "yes/no config config",
                "yes/no observable-behaviour observable-behaviour", "yes/no dependencies dependencies",
                "yes/no tooling tooling", "choice radius radius"), asked(new BlastRadiusService()));
    }

    @Test
    void radiusOptions() {
        ChoiceQuestion radius = BlastRadiusService.RADIUS;
        assertFalse(radius.text().isBlank());
        assertEquals(List.of("none", "one-extension", "several-extensions", "every-application", "undetermined"),
                List.copyOf(radius.options().keySet()));
        radius.options().forEach((id, description) -> assertFalse(description.isBlank(), id));
    }

    @Test
    void yesNoQuestionsHaveTheirTexts() {
        for (YesNoQuestion question : List.of(BlastRadiusService.API, BlastRadiusService.SPI, BlastRadiusService.CONFIG,
                BlastRadiusService.OBSERVABLE_BEHAVIOUR, BlastRadiusService.DEPENDENCIES, BlastRadiusService.TOOLING)) {
            assertFalse(question.text().isBlank());
            assertFalse(question.yesWhen().isBlank());
            assertFalse(question.noWhen().isBlank());
        }
    }

    /** Labels are shown without their check's id, so no two checks may share one. */
    @Test
    void noLabelIsSharedWithTestAdequacy() {
        List<String> labels = new ArrayList<>();
        for (ClassificationCheck check : List.of(new BlastRadiusService(), new TestAdequacyService())) {
            asked(check).forEach(line -> labels.add(line.substring(line.lastIndexOf(' ') + 1)));
        }
        assertEquals(labels.size(), labels.stream().distinct().count(), labels.toString());
    }

    private static List<String> asked(ClassificationCheck check) {
        List<String> asked = new ArrayList<>();
        check.ask(null, new CheckQuestions() {
            @Override
            public void yesNo(String questionId, String label, YesNoQuestion question) {
                asked.add("yes/no " + questionId + " " + label);
            }

            @Override
            public void choice(String questionId, String label, ChoiceQuestion question) {
                asked.add("choice " + questionId + " " + label);
            }
        });
        return asked;
    }
}
