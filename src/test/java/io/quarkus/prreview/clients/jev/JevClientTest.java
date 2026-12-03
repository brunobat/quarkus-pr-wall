package io.quarkus.prreview.clients.jev;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import dev.langchain4j.exception.InvalidRequestException;
import dev.langchain4j.http.client.jdk.JdkHttpClientBuilder;
import dev.langchain4j.model.decision.DecisionModel;
import dev.langchain4j.model.decision.request.DecisionRequest;
import dev.langchain4j.model.decision.request.DecisionRequestParameters;
import dev.langchain4j.model.decision.request.YesNoQuestion;
import dev.langchain4j.model.decision.response.DecisionResponse;
import dev.langchain4j.model.decision.response.YesNoAnswer;
import dev.langchain4j.model.typesafe.TypeSafeDecisionModel;
import io.quarkus.prreview.classification.checks.CheckQuestions;
import io.quarkus.prreview.classification.checks.ClassificationCheck;
import io.quarkus.prreview.classification.checks.TestAdequacyService;
import io.quarkus.prreview.classification.jev.JevSubmission;
import io.quarkus.prreview.classification.jev.model.ProjectContext;
import io.quarkus.prreview.clients.jev.model.JevDecision;
import io.quarkus.prreview.config.ReviewConfig;
import io.quarkus.prreview.triage.DiffFiles;
import io.quarkus.prreview.triage.model.PrContext;
import io.quarkus.prreview.triage.model.PullRequest;

class JevClientTest {

    static final ProjectContext CONTEXT = new ProjectContext("test", "Project context: a test repository.");

    static final DecisionRequest REQUEST = DecisionRequest.builder()
            .input("Changed files:\n- a.java (modified)\n\nUnified diff:\ndiff --git a/a.java b/a.java\n\"quoted\" é\n")
            .question("c.q", YesNoQuestion.of("Q?"))
            .build();

    private WireMockServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void submissionAtTheLimitIsSentOnce() {
        DecisionModel model = mock(DecisionModel.class);
        DecisionResponse response = DecisionResponse.builder().answer("c.q", YesNoAnswer.of(0.5)).build();
        when(model.decide(any(DecisionRequest.class))).thenReturn(response);
        int size = sizeWithModel("jev-latest");
        int tokens = SubmissionSize.estimatedTokens(size);
        int limit = tokens + ReviewConfig.Jev.ANSWER_TOKENS;

        JevDecision decision = new JevClient(model, config(limit), "jev-latest", "test-key").decide(REQUEST);

        assertSame(response, decision.response());
        assertEquals(size, decision.submissionChars());
        assertEquals(tokens, decision.estimatedTokens());
        assertEquals(limit, decision.limit());
        ArgumentCaptor<DecisionRequest> sent = ArgumentCaptor.forClass(DecisionRequest.class);
        verify(model).decide(sent.capture());
        assertEquals("jev-latest", sent.getValue().modelName());
    }

    @Test
    void submissionOverTheLimitIsNotSent() {
        DecisionModel model = mock(DecisionModel.class);
        int size = sizeWithModel("jev-latest");
        int tokens = SubmissionSize.estimatedTokens(size);
        int limit = tokens + ReviewConfig.Jev.ANSWER_TOKENS - 1;

        JevException e = assertThrows(SubmissionTooLargeException.class,
                () -> new JevClient(model, config(limit), "jev-latest", "test-key").decide(REQUEST));

        assertEquals(("submission is %d characters, estimated at %d tokens (3.0 characters per token); with 1000 tokens"
                + " kept for the answer it is over the limit of %d tokens").formatted(size, tokens, limit), e.getMessage());
        assertEquals(size, e.submissionChars());
        assertEquals(tokens, e.estimatedTokens());
        assertEquals(limit, e.limit());
        verify(model, never()).decide(any(DecisionRequest.class));
    }

    @Test
    void theFactsCountTowardTheLimit() {
        String diff = "diff --git a/a.java b/a.java\n--- a/a.java\n+++ b/a.java\n@@ -1 +1 @@\n-x\n+y\n";
        PrContext bare = new PrContext(new PullRequest(1, "t", "u", "OPEN", false, diff), DiffFiles.parse(diff));
        PrContext labelled = new PrContext(new PullRequest(1, "t", "u", "OPEN", false, diff,
                List.of("area/core", "area/arc", "area/vertx")), DiffFiles.parse(diff));
        DecisionRequest small = JevSubmission.of(bare, CONTEXT, List.of(new TestAdequacyService())).toDecisionRequest();
        DecisionRequest larger = JevSubmission.of(labelled, CONTEXT, List.of(new TestAdequacyService()))
                .toDecisionRequest();
        DecisionModel model = mock(DecisionModel.class);
        when(model.decide(any(DecisionRequest.class)))
                .thenReturn(DecisionResponse.builder().answer("c.q", YesNoAnswer.of(0.5)).build());
        JevClient client = new JevClient(model,
                config(SubmissionSize.estimatedTokens(sizeWithModel(small, "jev-latest")) + ReviewConfig.Jev.ANSWER_TOKENS),
                "jev-latest", "test-key");

        client.decide(small);
        JevException e = assertThrows(JevException.class, () -> client.decide(larger));

        assertTrue(e.estimatedTokens() + ReviewConfig.Jev.ANSWER_TOKENS > e.limit(), e.getMessage());
    }

    @Test
    void everyChecksQuestionsCountTowardTheLimit() {
        String diff = "diff --git a/a.java b/a.java\n--- a/a.java\n+++ b/a.java\n@@ -1 +1 @@\n-x\n+y\n";
        PrContext pr = new PrContext(new PullRequest(1, "t", "u", "OPEN", false, diff), DiffFiles.parse(diff));
        ClassificationCheck other = new ClassificationCheck() {
            @Override
            public String id() {
                return "other";
            }

            @Override
            public void ask(PrContext context, CheckQuestions questions) {
                questions.yesNo("q", "q", YesNoQuestion.of("Another question?"));
            }
        };
        DecisionRequest oneCheck = JevSubmission.of(pr, CONTEXT, List.of(new TestAdequacyService())).toDecisionRequest();
        DecisionRequest twoChecks = JevSubmission.of(pr, CONTEXT, List.of(new TestAdequacyService(), other))
                .toDecisionRequest();
        DecisionModel model = mock(DecisionModel.class);
        when(model.decide(any(DecisionRequest.class)))
                .thenReturn(DecisionResponse.builder().answer("c.q", YesNoAnswer.of(0.5)).build());
        JevClient client = new JevClient(model,
                config(SubmissionSize.estimatedTokens(sizeWithModel(oneCheck, "jev-latest")) + ReviewConfig.Jev.ANSWER_TOKENS),
                "jev-latest", "test-key");

        client.decide(oneCheck);
        JevException e = assertThrows(JevException.class, () -> client.decide(twoChecks));

        assertTrue(e.estimatedTokens() + ReviewConfig.Jev.ANSWER_TOKENS > e.limit(), e.getMessage());
        verify(model).decide(any(DecisionRequest.class));
    }

    @Test
    void tokensAreEstimatedAtThreeCharactersEachRoundedUp() {
        assertEquals(0, SubmissionSize.estimatedTokens(0));
        assertEquals(1, SubmissionSize.estimatedTokens(1));
        assertEquals(1, SubmissionSize.estimatedTokens(3));
        assertEquals(2, SubmissionSize.estimatedTokens(4));
        assertEquals(71_757, SubmissionSize.estimatedTokens(215_269));
    }

    @Test
    void modelFailureKeepsJevsMessage() {
        DecisionModel model = mock(DecisionModel.class);
        when(model.decide(any(DecisionRequest.class)))
                .thenThrow(new InvalidRequestException("{\"error\":\"max_tokens_exceeded\"}"));

        JevException e = assertThrows(JevException.class,
                () -> new JevClient(model, config(Integer.MAX_VALUE), "jev-latest", "test-key").decide(REQUEST));

        assertTrue(e.getMessage().contains("max_tokens_exceeded"), e.getMessage());
        assertEquals(sizeWithModel("jev-latest"), e.submissionChars());
    }

    /**
     * The measured size equals the length of the body the real TypeSafe model posts. The JDK HTTP client is
     * named because two client factories are on the classpath outside Quarkus.
     */
    @Test
    void measuredSizeEqualsTheBodyPosted() {
        server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
        server.stubFor(post(urlEqualTo("/v1/systemone")).willReturn(aResponse().withHeader("Content-Type",
                "application/json").withBody("{\"model\":\"jev-x\",\"answers\":{\"c.q\":{\"type\":\"noul\",\"noul\":0.5}}}")));
        DecisionModel model = TypeSafeDecisionModel.builder()
                .httpClientBuilder(new JdkHttpClientBuilder()).baseUrl(server.baseUrl()).apiKey("k").modelName("unused")
                .build();

        JevDecision decision = new JevClient(model, config(Integer.MAX_VALUE), "jev-x", "test-key").decide(REQUEST);

        String body = server.findAll(postRequestedFor(urlEqualTo("/v1/systemone"))).get(0).getBodyAsString();
        assertTrue(body.contains("\"model\":\"jev-x\""), body);
        assertEquals(body.length(), decision.submissionChars(), body);
    }

    private static int sizeWithModel(String modelName) {
        return sizeWithModel(REQUEST, modelName);
    }

    private static int sizeWithModel(DecisionRequest request, String modelName) {
        return SubmissionSize.of(request.toBuilder()
                .parameters(DecisionRequestParameters.builder()
                        .modelName(modelName).build())
                .build());
    }

    static ReviewConfig config(int limit) {
        return new ReviewConfig() {
            @Override
            public Gh gh() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Jev jev() {
                return new Jev() {
                    @Override
                    public int maxSubmissionTokens() {
                        return limit;
                    }

                    @Override
                    public String projectContext() {
                        throw new UnsupportedOperationException();
                    }
                };
            }

            @Override
            public Provenance provenance() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Path outputDir() {
                throw new UnsupportedOperationException();
            }
        };
    }

    @Test
    void theNotSetPlaceholderMeansNoKey() {
        DecisionModel model = mock(DecisionModel.class);

        assertTrue(new JevClient(model, config(1), "jev-latest", "a-key").keyConfigured());
        assertFalse(new JevClient(model, config(1), "jev-latest", "not-set").keyConfigured());
    }
}
