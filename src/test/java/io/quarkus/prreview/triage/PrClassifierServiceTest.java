package io.quarkus.prreview.triage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import dev.langchain4j.model.decision.DecisionModel;
import dev.langchain4j.model.decision.request.DecisionRequest;
import dev.langchain4j.model.decision.response.ChoiceAnswer;
import dev.langchain4j.model.decision.response.DecisionResponse;
import dev.langchain4j.model.decision.response.YesNoAnswer;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.Result;
import io.quarkus.prreview.classification.jev.model.CheckResult;
import io.quarkus.prreview.classification.jev.model.Classification;
import io.quarkus.prreview.classification.jev.model.JevResult;
import io.quarkus.prreview.classification.jev.model.QuestionResult;
import io.quarkus.prreview.clients.claude.ClassificationSummarizer;
import io.quarkus.prreview.it.support.FakeGh;
import io.quarkus.prreview.triage.model.PrOutcome;
import io.quarkus.test.InjectMock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@WithTestResource(FakeGh.class)
class PrClassifierServiceTest {

    @InjectMock
    DecisionModel model;

    @InjectMock
    ClassificationSummarizer summarizer;

    @Inject
    PrClassifierService classifier;

    @Test
    void onePrIsOneJevCallAndAnswersPassThroughUnchanged() {
        when(model.decide(any(DecisionRequest.class))).thenReturn(DecisionResponse.builder()
                .modelName("jev-test")
                .tokenUsage(new TokenUsage(10, 2))
                .answer("blast-radius-kind.api", YesNoAnswer.of(0.1))
                .answer("blast-radius-kind.spi", YesNoAnswer.of(0.2))
                .answer("blast-radius-kind.config", YesNoAnswer.of(0.3))
                .answer("blast-radius-kind.observable-behaviour", YesNoAnswer.of(0.4))
                .answer("blast-radius-kind.dependencies", YesNoAnswer.of(0.5))
                .answer("blast-radius-kind.tooling", YesNoAnswer.of(0.6))
                .answer("blast-radius-reach.consumers", ChoiceAnswer.builder().value("one-extension")
                        .probability("one-extension", 0.55).probability("undetermined", 0.45).build())
                .answer("test-adequacy.behaviour", YesNoAnswer.of(0.4999))
                .answer("test-adequacy.tests-changed", YesNoAnswer.of(0.9))
                .answer("test-adequacy.reach", ChoiceAnswer.builder().value("undetermined")
                        .probability("all", 0.7).probability("undetermined", 0.3).build())
                .answer("test-adequacy.assert", ChoiceAnswer.builder().value("all")
                        .probability("all", 1.0).build())
                .build());

        when(summarizer.summarize(any())).thenReturn(Result.<String>builder().content("A summary.").build());

        PrOutcome outcome = classifier.classify(101);
        JevResult.Answered jev = (JevResult.Answered) outcome.jev();
        Classification classification = jev.classification();
        assertEquals("A summary.", jev.summary().text());
        assertNotNull(outcome.size());
        assertNotNull(outcome.ci());

        ArgumentCaptor<DecisionRequest> sent = ArgumentCaptor.forClass(DecisionRequest.class);
        verify(model, times(1)).decide(sent.capture());
        assertEquals(List.of("blast-radius-kind.api", "blast-radius-kind.spi", "blast-radius-kind.config",
                "blast-radius-kind.observable-behaviour", "blast-radius-kind.dependencies", "blast-radius-kind.tooling",
                "blast-radius-reach.consumers", "test-adequacy.behaviour", "test-adequacy.tests-changed", "test-adequacy.reach",
                "test-adequacy.assert"), List.copyOf(sent.getValue().questions().keySet()));
        assertEquals("jev-latest", sent.getValue().modelName());

        assertEquals(List.of("blast-radius-kind", "blast-radius-reach", "test-adequacy"),
                classification.checks().stream().map(CheckResult::checkId).toList());
        List<QuestionResult> kind = classification.checks().getFirst().questions();
        assertEquals(new QuestionResult.YesNo(0.4), kind.get(3).answer());
        assertEquals("one-extension",
                ((QuestionResult.Choice) classification.checks().get(1).questions().getFirst().answer()).value());
        List<QuestionResult> answers = classification.checks().get(2).questions();
        assertEquals(new QuestionResult.YesNo(0.4999), answers.get(0).answer());
        assertEquals(new QuestionResult.YesNo(0.9), answers.get(1).answer());
        QuestionResult.Choice reach = (QuestionResult.Choice) answers.get(2).answer();
        assertEquals("undetermined", reach.value());
        assertEquals(0.7, reach.probabilities().get("all"));
        assertEquals("all", ((QuestionResult.Choice) answers.get(3).answer()).value());
        assertEquals("jev-test", classification.jevModel());
        assertEquals(10, classification.tokenUsage().inputTokenCount());
        assertEquals(101, classification.pr().pullRequest().number());
        assertEquals("core/runtime/src/main/java/io/quarkus/Foo.java",
                classification.pr().changedFiles().getFirst().path());
    }
}
