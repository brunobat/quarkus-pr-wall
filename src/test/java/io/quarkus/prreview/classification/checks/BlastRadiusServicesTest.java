package io.quarkus.prreview.classification.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.langchain4j.model.decision.request.ChoiceQuestion;
import dev.langchain4j.model.decision.request.YesNoQuestion;

/**
 * Pins the shape of the two blast-radius checks: their ids and names, the question ids, their labels and types in
 * order, and the consumers option ids, which the rest of the app, the {@code jev} stub and the README rely on. The
 * wording is left free, so it can be tried against {@code jev} without changing this test; only that every text is
 * present is checked.
 */
class BlastRadiusServicesTest {

    @Test
    void kindAsksSixYesNoQuestionsInOrder() {
        BlastRadiusKindService kind = new BlastRadiusKindService();
        assertEquals("blast-radius-kind", kind.id());
        assertEquals("blast radius - kind", kind.name());
        assertEquals(List.of("yes/no api api", "yes/no spi spi", "yes/no config config",
                "yes/no observable-behaviour observable-behaviour", "yes/no dependencies dependencies",
                "yes/no tooling tooling"), asked(kind));
    }

    @Test
    void reachAsksOneChoiceQuestion() {
        BlastRadiusReachService reach = new BlastRadiusReachService();
        assertEquals("blast-radius-reach", reach.id());
        assertEquals("blast radius - reach", reach.name());
        assertEquals(List.of("choice consumers consumers"), asked(reach));
    }

    @Test
    void consumersOptions() {
        ChoiceQuestion consumers = BlastRadiusReachService.CONSUMERS;
        assertFalse(consumers.text().isBlank());
        assertEquals(List.of("none", "one-extension", "several-extensions", "every-application", "undetermined"),
                List.copyOf(consumers.options().keySet()));
        consumers.options().forEach((id, description) -> assertFalse(description.isBlank(), id));
    }

    @Test
    void yesNoQuestionsHaveTheirTexts() {
        for (YesNoQuestion question : List.of(BlastRadiusKindService.API, BlastRadiusKindService.SPI,
                BlastRadiusKindService.CONFIG, BlastRadiusKindService.OBSERVABLE_BEHAVIOUR,
                BlastRadiusKindService.DEPENDENCIES, BlastRadiusKindService.TOOLING)) {
            assertFalse(question.text().isBlank());
            assertFalse(question.yesWhen().isBlank());
            assertFalse(question.noWhen().isBlank());
        }
    }

    /** The summaries list answers without their check, so no two checks may share a label. */
    @Test
    void noLabelIsShared() {
        List<String> labels = new ArrayList<>();
        for (ClassificationCheck check : List.of(new BlastRadiusKindService(), new BlastRadiusReachService(),
                new TestAdequacyService())) {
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
