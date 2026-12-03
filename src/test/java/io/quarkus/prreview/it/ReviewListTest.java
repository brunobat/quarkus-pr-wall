package io.quarkus.prreview.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.prreview.classification.jev.model.Classification;
import io.quarkus.prreview.it.support.ClaudeWireMock;
import io.quarkus.prreview.it.support.FakeGh;
import io.quarkus.prreview.it.support.JevWireMock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

/** {@code review <pr>...} end to end: per-PR errors are noted and the run goes on; the exit-code rule. */
@QuarkusMainTest
@WithTestResource(FakeGh.class)
class ReviewListTest {

    static final Path CALLS_LOG = FakeGh.CALLS_LOG;

    static JevWireMock jev;
    static ClaudeWireMock claude;

    @TempDir
    Path out;

    @BeforeAll
    static void startStubs() {
        jev = JevWireMock.start();
        claude = ClaudeWireMock.start();
    }

    @AfterAll
    static void stopStubs() {
        jev.close();
        claude.close();
    }

    @BeforeEach
    void resetStubs() {
        jev.reset();
        claude.reset();
    }

    @Test
    void aFailureInTheMiddleIsNotedAndTheRunGoesOn(QuarkusMainLauncher launcher) throws IOException {
        // Only PR 102's diff has this line.
        jev.failWhenBodyContains("assertEquals(2, new Foo().x)", 400,
                "{\"error\": {\"type\": \"max_tokens_exceeded\", \"message\": \"input too long\"}}");

        LaunchResult result = launcher.launch("review", "101", "102", "104", "--output-dir", out.toString());

        assertEquals(0, result.exitCode(), result.getOutput());
        List<String> stdout = result.getOutputStream();
        assertEquals(List.of("PR #101 - blast radius - kind, blast radius - reach, test adequacy", "PR #102 - blast radius - kind, blast radius - reach, test adequacy", "PR #104 - blast radius - kind, blast radius - reach, test adequacy"),
                stdout.stream().filter(l -> l.startsWith("PR #")).toList(), result.getOutput());
        String middle = block(stdout, 102);
        assertTrue(middle.contains("  not classified: jev: "), middle);
        assertTrue(middle.contains("max_tokens_exceeded"), middle);
        assertTrue(block(stdout, 101).contains("Summary (Claude): "), result.getOutput());
        assertTrue(block(stdout, 104).contains("Summary (Claude): "), result.getOutput());
        // Size comes from its own gh call: 104's fails, and only its size is unavailable.
        assertTrue(block(stdout, 101).contains("Size: 2 files changed, +12 -3\n"), result.getOutput());
        assertTrue(block(stdout, 102).contains("Size: unavailable\n"), result.getOutput());
        assertTrue(block(stdout, 104).contains("Size: unavailable\n"), result.getOutput());
        assertTrue(Files.readString(out.resolve("review-104.md")).contains("## Size (GitHub)\n\nunavailable\n"));
        // Checks come from their own gh call too. 101's failed checks don't change its classification or the
        // exit code; 102 has no answer for its checks.
        assertTrue(block(stdout, 101).contains("CI: 5 of 9 not passed\n"), result.getOutput());
        assertTrue(block(stdout, 101).contains("  CI Merge Gate (status)  "), result.getOutput());
        assertTrue(block(stdout, 102).contains("CI: unavailable\n"), result.getOutput());
        assertTrue(block(stdout, 104).contains("CI: all 3 passed, skipped or neutral\n"), result.getOutput());
        assertTrue(Files.readString(out.resolve("review-101.md"))
                .contains("## CI checks (GitHub)\n\n5 of 9 not passed.\n"));
        // A blank line between blocks. Log lines are captured with stdout here, so they are left out.
        List<String> results = stdout.stream().filter(l -> !l.matches("^\\d{4}-\\d\\d-\\d\\d .*")).toList();
        int second = results.indexOf("PR #102 - blast radius - kind, blast radius - reach, test adequacy");
        assertEquals("", results.get(second - 1), result.getOutput());

        String report102 = Files.readString(out.resolve("review-102.md"));
        assertTrue(report102.contains("## Not classified"), report102);
        assertTrue(report102.contains("max_tokens_exceeded"), report102);
        assertFalse(report102.contains("## Classification"), report102);
        assertTrue(Files.readString(out.resolve("review-101.md")).contains("## Classification"));
        assertTrue(Files.readString(out.resolve("review-104.md")).contains("## Classification"));
        assertEquals(3, jev.posts().size());
        assertEquals(2, claude.posts().size());
    }

    @Test
    void whenEveryPrFailsTheExitCodeIsOne(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("review", "131", "406", "--output-dir", out.toString());

        assertEquals(1, result.exitCode(), result.getOutput());
        assertTrue(block(result.getOutputStream(), 131).contains("  not classified: gh: error connecting to api.github.com"),
                result.getOutput());
        assertTrue(block(result.getOutputStream(), 406).contains("  not classified: gh: "), result.getOutput());
        assertTrue(Files.readString(out.resolve("review-131.md")).startsWith("# PR #131\n"));
        String report406 = Files.readString(out.resolve("review-406.md"));
        assertTrue(report406.contains("too_large"), report406);
        // gh pr view worked and only the diff failed, so the report keeps the title.
        assertTrue(report406.startsWith("# PR #406: Reformat everything\n"), report406);
        // GitHub refused the diff, but its size counts are still known.
        assertTrue(block(result.getOutputStream(), 406).contains("Size: 1244 files changed, +17 -19751\n"),
                result.getOutput());
        assertTrue(report406.contains("- Changed files: 1244\n- Lines added: 17\n- Lines deleted: 19751\n"), report406);
        assertTrue(block(result.getOutputStream(), 131).contains("Size: unavailable\n"), result.getOutput());
        assertTrue(block(result.getOutputStream(), 406).contains("CI: unavailable\n"), result.getOutput());
        assertTrue(report406.contains("## CI checks (GitHub)\n\nunavailable\n"), report406);
        assertEquals(0, jev.posts().size());
        assertEquals(0, claude.posts().size());
    }

    @Test
    void aSinglePrOverTheConfiguredLimitIsAnError(QuarkusMainLauncher launcher) throws IOException {
        System.setProperty("pr-review.jev.max-submission-tokens", "1000");
        try {
            LaunchResult result = launcher.launch("review", "101", "--output-dir", out.toString());

            assertEquals(1, result.exitCode(), result.getOutput());
            String block = block(result.getOutputStream(), 101);
            assertTrue(block.matches("(?s).*  not classified: submission estimated at \\d+ tokens \\+ 1000 for the answer exceeds limit 1000\n.*"), block);
            String report = Files.readString(out.resolve("review-101.md"));
            assertTrue(report.contains("## Not classified"), report);
            assertTrue(report.contains("(limit 1000 tokens)\n- Submission characters: "), report);
            assertTrue(report.contains("tokens kept for the answer it is over the limit of 1000 tokens"), report);
            // Too large for jev, but its size is reported.
            assertTrue(block.contains("Size: 2 files changed, +12 -3\n"), block);
            assertTrue(block.contains("CI: 5 of 9 not passed\n"), block);
            assertTrue(report.contains("## Size (GitHub)\n\n- Changed files: 2\n"), report);
            assertEquals(0, jev.posts().size());
        } finally {
            System.clearProperty("pr-review.jev.max-submission-tokens");
        }
    }

    @Test
    void anUnwritableOutputDirIsAnError(QuarkusMainLauncher launcher) throws IOException {
        Path file = Files.writeString(out.resolve("file"), "x");

        LaunchResult result = launcher.launch("review", "101", "--output-dir", file.resolve("reports").toString());

        assertEquals(1, result.exitCode(), result.getOutput());
        String block = block(result.getOutputStream(), 101);
        assertTrue(block.contains("Summary (Claude): "), block);
        assertTrue(block.contains("Report: not written: "), block);
        try (var files = Files.list(out)) {
            assertEquals(List.of(file), files.toList(), "no partial file");
        }
    }

    @Test
    void aMissingJevKeyStopsTheRunBeforeAnyPr(QuarkusMainLauncher launcher) throws IOException {
        // "not-set" is what application.yml resolves to when TYPESAFE_API_KEY is not set; profile-qualified, so it
        // outranks the test profile's key.
        System.setProperty("%test.quarkus.langchain4j.typesafe.api-key", "not-set");
        long ghCalls = ghCalls();
        try {
            LaunchResult result = launcher.launch("review", "101", "102", "--output-dir", out.toString());

            assertEquals(1, result.exitCode(), result.getOutput());
            assertEquals(List.of("error: no jev API key; set TYPESAFE_API_KEY"), result.getErrorStream(),
                    result.getErrorOutput());
            // A setup error stops before any PR, so there is no summary.
            assertTrue(result.getOutputStream().stream().noneMatch(l -> l.startsWith("Done: ")), result.getOutput());
            assertEquals("", String.join("", result.getOutputStream().stream()
                    .filter(l -> l.startsWith("PR #")).toList()), result.getOutput());
            assertEquals(ghCalls, ghCalls(), "no gh invocation");
            try (var files = Files.list(out)) {
                assertEquals(List.of(), files.toList(), "nothing written");
            }
            assertEquals(0, jev.posts().size());
        } finally {
            System.clearProperty("%test.quarkus.langchain4j.typesafe.api-key");
        }
    }

    @Test
    void anUnexpectedErrorEndsOnlyItsPr(QuarkusMainLauncher launcher) {
        // 160's check rollup holds a null entry.
        LaunchResult result = launcher.launch("review", "101", "160", "102", "--output-dir", out.toString());

        assertEquals(0, result.exitCode(), result.getOutput());
        List<String> stdout = result.getOutputStream();
        assertEquals("PR #160 - blast radius - kind, blast radius - reach, test adequacy\n"
                + "  failed: unexpected error: NullPointerException: Cannot invoke \"io.quarkus.prreview.clients.gh.model"
                + ".GhCheck.typename()\" because \"check\" is null\n"
                + "Report: not written: unexpected error\n", throughReport(block(stdout, 160)));
        assertTrue(block(stdout, 101).contains("Report: " + out.resolve("review-101.md")), result.getOutput());
        assertTrue(block(stdout, 102).contains("Report: " + out.resolve("review-102.md")), result.getOutput());
        assertTrue(Files.exists(out.resolve("review-101.md")));
        assertTrue(Files.exists(out.resolve("review-102.md")));
        assertFalse(Files.exists(out.resolve("review-160.md")));
        // One ERROR record, with its stack trace.
        List<String> lines = result.getOutput().lines().toList();
        assertEquals(1, lines.stream().filter(l -> l.contains(" ERROR ") && l.contains("PR #160: unexpected error"))
                .count(), result.getOutput());
        assertTrue(lines.stream().anyMatch(l -> l.startsWith("\tat io.quarkus.prreview.")), result.getOutput());
        // The run's summary still follows.
        assertTrue(stdout.stream().anyMatch(l -> l.matches("Done: 3 numbers in \\S+ — 2 reviewed, 0 not PRs, 1 failed")),
                result.getOutput());
    }

    @Test
    void theRunEndsWithASummaryOfHowEachNumberEnded(QuarkusMainLauncher launcher) {
        // 101 reviewed, 58521 not a PR, 406 failed (diff refused), 121 a reviewed draft, 140 reviewed and waiting for
        // approval; 101 is given twice.
        LaunchResult result = launcher.launch("review", "101", "58521", "406", "121", "101", "140", "--output-dir",
                out.toString());

        assertEquals(0, result.exitCode(), result.getOutput());
        List<String> stdout = result.getOutputStream().stream().filter(l -> !l.matches("^\\d{4}-\\d\\d-\\d\\d .*"))
                .toList();
        int done = stdout.size() - 2;
        assertEquals("", stdout.get(done - 1), result.getOutput());
        assertTrue(stdout.get(done).matches("Done: 5 numbers in [0-9]+\\.[0-9]s — 3 reviewed, 1 not a PR, 1 failed"
                + " \\(1 draft, 1 waiting for approval\\)"), stdout.get(done));
        assertEquals("Reports: " + out, stdout.get(done + 1));
    }

    @Test
    void workflowsWaitingForApprovalAreReported(QuarkusMainLauncher launcher) throws IOException {
        // 140: two passing checks and a suite awaiting approval; 141: the same with a failed check; 142: awaiting
        // approval with no checks; 144: no checks and only queued suites; 145: the suites cannot be read.
        long before = ghCalls();
        LaunchResult result = launcher.launch("review", "140", "141", "142", "144", "145", "--output-dir",
                out.toString());

        List<String> stdout = result.getOutputStream();
        assertTrue(block(stdout, 140).contains("CI: workflows waiting for maintainer approval; only 2 checks ran (all 2"
                + " passed, skipped or neutral)\n"), result.getOutput());
        assertTrue(block(stdout, 141).contains("CI: workflows waiting for maintainer approval; only 3 checks ran (1 of 3"
                + " not passed)\n  Check "), result.getOutput());
        assertTrue(block(stdout, 141).contains("  Lint (Quarkus Bot)  FAILURE"), result.getOutput());
        assertTrue(block(stdout, 142).contains("CI: workflows waiting for maintainer approval; no checks ran\n"),
                result.getOutput());
        assertTrue(block(stdout, 144).contains("CI: no workflow runs on the head commit\n"), result.getOutput());
        assertTrue(block(stdout, 145).contains("CI: all 1 passed, skipped or neutral (approval status unavailable)\n"),
                result.getOutput());
        assertTrue(Files.readString(out.resolve("review-140.md")).contains("## CI checks (GitHub)\n\nWorkflows waiting"
                + " for maintainer approval; only 2 checks ran (all 2 passed, skipped or neutral).\n"));
        assertTrue(Files.readString(out.resolve("review-142.md")).contains("## CI checks (GitHub)\n\nWorkflows waiting"
                + " for maintainer approval; no checks ran.\n"));

        // One warning line for the failed suites read, and no stack trace.
        List<String> lines = result.getOutput().lines().toList();
        assertEquals(1, lines.stream().filter(l -> l.contains(" WARN ") && l.endsWith("PR #145: approval status"
                + " unavailable: gh: HTTP 502: Bad Gateway (https://api.github.com/repos/quarkusio/quarkus/commits/"
                + "1450000000000000000000000000000000000145/check-suites?per_page=100)")).count(), result.getOutput());
        assertTrue(lines.stream().noneMatch(l -> l.startsWith("\tat ")), result.getOutput());
        // One suites read per PR, for its head commit.
        List<String> suites = callsSince(before).stream().filter(c -> c.contains("/check-suites")).toList();
        assertEquals(5, suites.size(), suites.toString());
        assertTrue(suites.contains("api repos/quarkusio/quarkus/commits/1440000000000000000000000000000000000144"
                + "/check-suites?per_page=100"), suites.toString());
    }

    @Test
    void failureDetailsComeOnlyFromTheHeadCommitsBotComment(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("review", "101", "106", "107", "108", "--output-dir", out.toString());
        List<String> stdout = result.getOutputStream();

        // 101: quarkus-bot's comment for the head commit names the failing tests, one flaky.
        String pr101 = block(stdout, 101);
        assertTrue(pr101.matches("(?s).*JVM Tests - JDK 21 \\(Quarkus CI\\) +FAILURE +io\\.quarkus\\.vertx\\.http"
                + "\\.filters\\.GracefulShutdownFilterTest\\.test +yes +Timeout waiting for response - "
                + "java\\.lang\\.RuntimeException\n.*"), pr101);
        assertTrue(pr101.matches("(?s).*JVM Integration Tests - JDK 17 \\(Quarkus CI\\) +FAILURE +Failed to execute "
                + "goal .*"), pr101);
        // A flaky test in a job that passed is not in the failure table, but in the flaky list after it.
        String failureTable = pr101.substring(pr101.indexOf("  Check "), pr101.indexOf("Flaky: "));
        assertFalse(failureTable.contains("CompressionEnabledTestCase"), pr101);
        assertTrue(pr101.contains("  JVM Tests - JDK 17 Windows (Quarkus CI)  io.quarkus.undertow.test.compress"
                + ".CompressionEnabledTestCase.testCompressed\n"), pr101);
        String report101 = Files.readString(out.resolve("review-101.md"));
        assertTrue(report101.contains("[`io.quarkus.vertx.http.filters.GracefulShutdownFilterTest.test`]("
                + "https://develocity.quarkus.io/scans/tests?"), report101);
        assertTrue(report101.contains(" · [scan](https://develocity.quarkus.io/s/hzvs2pygcxpvk) |"), report101);

        // 106: only a comment for an earlier commit; 107: quarkus-bot never commented; 108: comments unreadable.
        assertTrue(block(stdout, 106).contains("details unavailable"), result.getOutput());
        assertFalse(block(stdout, 106).contains("MaxFrameSizeTest"), result.getOutput());
        assertTrue(block(stdout, 107).contains("no source for failure details"), result.getOutput());
        assertTrue(block(stdout, 108).contains("CI: 1 of 2 not passed\n"), result.getOutput());
        assertTrue(block(stdout, 108).contains("details unavailable"), result.getOutput());
        assertTrue(block(stdout, 108).contains("\nFlaky: unavailable\n"), result.getOutput());
    }

    @Test
    void factsAreReadInBulkWithOneListCallPerFact(QuarkusMainLauncher launcher) throws IOException {
        long before = ghCalls();
        LaunchResult result = launcher.launch("review", "101", "103", "106", "107", "--output-dir", out.toString());

        List<String> calls = callsSince(before);
        assertEquals(4, calls.stream().filter(c -> c.startsWith("pr list ")).count(), calls.toString());
        assertTrue(calls.contains("pr list --state all --search 101 103 106 107 --json number,author,body,baseRefOid,"
                + "commits --limit 4 -R quarkusio/quarkus"), calls.toString());
        assertTrue(calls.contains("pr list --state all --search 101 103 106 107 --json number,additions,deletions,"
                + "changedFiles --limit 4 -R quarkusio/quarkus"), calls.toString());
        // Comments for every PR, whatever its checks say (103 has none).
        assertTrue(calls.contains("pr list --state all --search 101 103 106 107 --json number,comments --limit 4 "
                + "-R quarkusio/quarkus"), calls.toString());
        assertEquals(List.of(), factViews(calls), "no per-PR fact call");
        List<String> stdout = result.getOutputStream();
        assertTrue(block(stdout, 101).contains("Size: 2 files changed, +12 -3\n"), result.getOutput());
        assertTrue(block(stdout, 101).contains("CI: 5 of 9 not passed\n"), result.getOutput());
        assertTrue(block(stdout, 101).contains("GracefulShutdownFilterTest"), result.getOutput());
        assertTrue(block(stdout, 103).contains("CI: no workflow runs on the head commit\n"), result.getOutput());
        assertTrue(block(stdout, 107).contains("no source for failure details"), result.getOutput());
        // Who wrote each PR comes from the bulk read too, except 103, whose bulk answer has exactly 100 commits, where
        // gh cuts the list off. Its own answer has one commit, by the PR author: no one else to list.
        assertTrue(calls.contains("pr list --state all --search 101 103 106 107 --json number,author,body,baseRefOid,"
                + "commits --limit 4 -R quarkusio/quarkus"), calls.toString());
        assertEquals(List.of("pr view 103 --json author,body,baseRefOid,commits -R quarkusio/quarkus"),
                authorshipViews(calls));
        assertTrue(block(stdout, 103).contains("Author: bob (community) · AI: none declared\n"), result.getOutput());
    }

    @Test
    void aPrMissingFromTheBulkResultsOrInAFailedBulkCallIsReadOnItsOwn(QuarkusMainLauncher launcher)
            throws IOException {
        long before = ghCalls();
        LaunchResult result = launcher.launch("review", "107", "109", "--output-dir", out.toString());

        // 109 is left out of every list.
        List<String> calls = callsSince(before);
        assertEquals(List.of("pr view 109 --json additions,deletions,changedFiles -R quarkusio/quarkus",
                "pr view 109 --json headRefOid,statusCheckRollup -R quarkusio/quarkus",
                "pr view 109 --json comments -R quarkusio/quarkus"), factViews(calls));
        assertEquals(List.of("pr view 109 --json author,body,baseRefOid,commits -R quarkusio/quarkus"),
                authorshipViews(calls));
        // The same output as for 107, whose facts came in bulk: only the number and title differ (the number as a whole
        // word, since the temporary directory's name may contain its digits).
        assertEquals(throughReport(block(result.getOutputStream(), 107)).replaceAll("\\b107\\b", "109"),
                throughReport(block(result.getOutputStream(), 109)));

        before = ghCalls();
        result = launcher.launch("review", "101", "111", "--output-dir", out.toString());

        // Listing 111 fails, so every PR of that batch is read on its own.
        calls = callsSince(before);
        assertEquals(6, factViews(calls).size(), calls.toString());
        assertEquals(List.of("pr view 101 --json author,body,baseRefOid,commits -R quarkusio/quarkus",
                "pr view 111 --json author,body,baseRefOid,commits -R quarkusio/quarkus"), authorshipViews(calls));
        assertTrue(block(result.getOutputStream(), 101).contains("CI: 5 of 9 not passed\n"), result.getOutput());
        assertTrue(block(result.getOutputStream(), 101).contains("Author: alice (team) · AI: none declared\n"),
                result.getOutput());
        assertTrue(block(result.getOutputStream(), 111).contains("no source for failure details"),
                result.getOutput());
    }

    @Test
    void oneHundredCommentsAreReadAgainAndUnrequestedPrsAreDropped(QuarkusMainLauncher launcher)
            throws IOException {
        long before = ghCalls();
        LaunchResult result = launcher.launch("review", "110", "--output-dir", out.toString());

        assertEquals(List.of("pr view 110 --json comments -R quarkusio/quarkus"), factViews(callsSince(before)));
        // The full list has quarkus-bot's welcome comment; the cut-off one would have said "no source".
        String block = block(result.getOutputStream(), 110);
        assertTrue(block.contains("details unavailable"), block);
        assertTrue(block.contains("Size: 1 files changed, +1 -1\n"), block);
        // The search also returned PR 101, which nobody asked for.
        assertFalse(result.getOutput().contains("#101"), result.getOutput());
        assertFalse(Files.exists(out.resolve("review-101.md")));
    }

    @Test
    void everyPrShowsWhoWroteItWithOneLookupPerPr(QuarkusMainLauncher launcher) throws IOException {
        long before = ghCalls();
        LaunchResult result = launcher.launch("review", "101", "--output-dir", out.toString());

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        List<String> calls = callsSince(before);
        assertEquals(List.of("api repos/quarkusio/quarkus/pulls/101 --jq .author_association"), apiCalls(calls));
        // Who wrote it came from the bulk read: no per-PR call for it.
        assertEquals(List.of(), authorshipViews(calls));
        assertTrue(calls.contains("pr list --state all --search 101 --json number,author,body,baseRefOid,commits "
                + "--limit 1 -R quarkusio/quarkus"), calls.toString());
        assertTrue(block(result.getOutputStream(), 101).contains("Author: alice (team) · AI: none declared\n"),
                result.getOutput());
        String report = Files.readString(out.resolve("review-101.md"));
        assertTrue(report.contains("## Provenance (GitHub)\n\nAuthor: alice (team) · AI: none declared\n\nRead at "),
                report);
    }

    @Test
    void aFailedLookupOrAnUnreadableAuthorshipNeverStopsAPrBeingClassified(QuarkusMainLauncher launcher)
            throws IOException {
        // 104's association lookup fails; 112 has no authorship at all.
        LaunchResult result = launcher.launch("review", "104", "112", "--output-dir", out.toString());

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        String block104 = block(result.getOutputStream(), 104);
        assertTrue(block104.contains("  test adequacy: behaviour "), block104);
        assertTrue(block104.contains("Author: carol (other: association lookup failed: gh: Server Error (HTTP 502))"
                + " · AI: none declared\n"), block104);
        String block112 = block(result.getOutputStream(), 112);
        assertTrue(block112.contains("  test adequacy: behaviour "), block112);
        assertTrue(block112.contains("Author: unavailable\n"), block112);
        assertTrue(Files.readString(out.resolve("review-112.md")).contains("## Provenance (GitHub)\n\nunavailable\n"));
    }

    @Test
    void aPrThatCouldNotBeFetchedStillShowsWhoWroteIt(QuarkusMainLauncher launcher) throws IOException {
        LaunchResult result = launcher.launch("review", "114", "--output-dir", out.toString());

        String block = block(result.getOutputStream(), 114);
        assertTrue(block.contains("  not classified: gh: GraphQL"), block);
        assertTrue(block.contains("Author: gina (community) · AI: none declared\n"), block);
        assertTrue(Files.readString(out.resolve("review-114.md"))
                .contains("## Provenance (GitHub)\n\nAuthor: gina (community) · AI: none declared\n"));
    }

    @Test
    void aSecondCommitAuthorIsLookedUpOnceWithCachedCallsAndATrailerCoAuthorNever(QuarkusMainLauncher launcher)
            throws IOException {
        // 113: hank's PR with a commit by helper that names trailer-person as co-author; 115: ivy's PR with a commit
        // by helper too, on another base commit, as open PRs almost always are.
        long before = ghCalls();
        LaunchResult result = launcher.launch("review", "113", "115", "--output-dir", out.toString());

        assertEquals(0, result.exitCode(), result.getErrorOutput());
        List<String> api = apiCalls(callsSince(before));
        assertEquals(List.of("api repos/quarkusio/quarkus/pulls/113 --jq .author_association",
                "api orgs/quarkusio/members/helper -i --cache 3600s",
                "api repos/quarkusio/quarkus/commits?author=helper&sha=1405df66cbe219b0bf6355bc3d60361a8376b6b4"
                        + "&per_page=1 --cache 3600s",
                "api repos/quarkusio/quarkus/pulls/115 --jq .author_association"), api);
        assertFalse(callsSince(before).stream().anyMatch(c -> c.contains("trailer-person")), api.toString());
        assertTrue(block(result.getOutputStream(), 113).contains(
                "Author: hank (community) · AI: none declared · Commits: helper (community)\n"), result.getOutput());
        assertTrue(block(result.getOutputStream(), 115).contains(
                "Author: ivy (first-time) · AI: none declared · Commits: helper (community)\n"), result.getOutput());
    }

    @Test
    void helpWorksWhateverTheSetupErrors(QuarkusMainLauncher launcher) {
        // No jev key and an unreadable project context: both are checked only once a run starts.
        System.setProperty("%test.quarkus.langchain4j.typesafe.api-key", "not-set");
        System.setProperty("pr-review.jev.project-context", out.resolve("missing.txt").toString());
        try {
            LaunchResult result = launcher.launch("review", "--help");

            assertEquals(0, result.exitCode(), result.getOutput());
            assertTrue(result.getOutput().contains("--output-dir"), result.getOutput());
        } finally {
            System.clearProperty("%test.quarkus.langchain4j.typesafe.api-key");
            System.clearProperty("pr-review.jev.project-context");
        }
    }

    /**
     * A number GitHub says is not a pull request: one line, no report, no further lookups. The fake gh has no fixture
     * for 58521, so it fails it as the real gh does and answers 404 on its REST path.
     */
    @Test
    void aNumberThatIsNotAPullRequestIsOneLine(QuarkusMainLauncher launcher) throws IOException {
        long before = ghCalls();

        LaunchResult result = launcher.launch("review", "101", "58521", "--output-dir", out.toString());

        assertEquals(0, result.exitCode(), result.getOutput());
        List<String> stdout = result.getOutputStream();
        int line = stdout.indexOf("PR #58521: not a pull request in quarkusio/quarkus");
        assertTrue(line > 0, result.getOutput());
        assertEquals("", stdout.get(line - 1), result.getOutput());
        // The line is the number's whole block, and nothing else names it: no warning, no stack trace.
        assertEquals(List.of(stdout.get(line)), stdout.stream().filter(l -> l.contains("58521")).toList(),
                result.getOutput());
        assertTrue(stdout.stream().noneMatch(l -> l.startsWith("\tat ")), result.getOutput());
        assertFalse(Files.exists(out.resolve("review-58521.md")));
        assertTrue(Files.exists(out.resolve("review-101.md")));

        // Once GitHub answered 404, no other gh call names 58521.
        List<String> calls = callsSince(before);
        int status = calls.indexOf("api repos/quarkusio/quarkus/pulls/58521 -i");
        assertTrue(status >= 0, calls.toString());
        assertTrue(calls.subList(status + 1, calls.size()).stream().noneMatch(c -> c.contains("58521")),
                calls.toString());
        // Before it, only the run-wide bulk reads and the metadata read named it.
        assertEquals(List.of("pr view 58521 --json number,title,url,state,isDraft,labels -R quarkusio/quarkus"),
                calls.subList(0, status).stream().filter(c -> c.contains("58521") && !c.startsWith("pr list "))
                        .toList());
    }

    @Test
    void aSingleNumberThatIsNotAPullRequestIsAnErrorLoggedInFullAtDebugLevel(QuarkusMainLauncher launcher) {
        String category = "quarkus.log.category.\"io.quarkus.prreview\".level";
        System.setProperty(category, "DEBUG");
        LaunchResult result;
        try {
            result = launcher.launch("review", "58521", "--output-dir", out.toString());
        } finally {
            System.clearProperty(category);
            // The log manager is shared across launches in this JVM: put the level back for later tests.
            java.util.logging.Logger.getLogger("io.quarkus.prreview").setLevel(null);
        }

        assertEquals(1, result.exitCode(), result.getOutput());
        assertTrue(result.getOutputStream().contains("PR #58521: not a pull request in quarkusio/quarkus"),
                result.getOutput());
        String output = result.getOutput();
        assertTrue(output.contains("DEBUG [io.quarkus.prreview.triage.PrClassifierService] (main) PR #58521: not a pull request:"
                + " gh: GraphQL: Could not resolve to a PullRequest with the number of 58521."), output);
        assertTrue(output.lines().anyMatch(l -> l.startsWith("\tat ")), output);
    }

    /**
     * Each failed {@code gh} read gives one warning line naming the PR and {@code gh}'s message, with no stack trace.
     * Under {@code @QuarkusMainTest} log lines are captured with stdout, so the assertions read the captured output.
     */
    @Test
    void eachFailedReadIsOneWarningLine(QuarkusMainLauncher launcher) {
        // 130: every bulk read and its size, checks and authorship reads fail; 131: its metadata read fails.
        LaunchResult result = launcher.launch("review", "130", "131", "--output-dir", out.toString());

        String output = result.getOutput();
        List<String> lines = output.lines().toList();
        assertTrue(lines.stream().noneMatch(l -> l.startsWith("\tat ")), output);
        assertTrue(lines.stream().noneMatch(l -> l.startsWith("Caused by: ")), output);

        String rateLimit = "gh: HTTP 403: API rate limit exceeded for installation ID 1234. (https://api.github.com/graphql)";
        for (String fact : List.of("sizes", "checks", "authorships")) {
            assertOneWarning(lines, "bulk " + fact + " for PRs [130, 131] failed; each is read on its own: " + rateLimit,
                    output);
        }
        assertOneWarning(lines, "PR #130: size unavailable: " + rateLimit, output);
        assertOneWarning(lines, "PR #130: checks unavailable: gh: HTTP 502: Bad Gateway (https://api.github.com/graphql)",
                output);
        assertOneWarning(lines, "PR #130: provenance unavailable: gh: error connecting to api.github.com", output);
        assertOneWarning(lines, "PR #131: not classified: gh: error connecting to api.github.com", output);

        // The facts still read unavailable, and the reason carries gh's message.
        String block130 = block(result.getOutputStream(), 130);
        assertTrue(block130.contains("Size: unavailable\n"), block130);
        assertTrue(block130.contains("CI: unavailable\n"), block130);
        assertTrue(block130.contains("Author: unavailable\n"), block130);
        String block131 = block(result.getOutputStream(), 131);
        assertTrue(block131.contains("  not classified: gh: error connecting to api.github.com\n"), block131);
    }

    private static void assertOneWarning(List<String> lines, String message, String output) {
        List<String> matching = lines.stream().filter(l -> l.endsWith(message)).toList();
        assertEquals(1, matching.size(), message + "\n" + output);
        assertTrue(matching.getFirst().contains(" WARN "), matching.getFirst());
    }

    /** The per-PR {@code gh pr view} calls for who wrote a PR, in order. */
    private static List<String> authorshipViews(List<String> calls) {
        return calls.stream().filter(c -> c.startsWith("pr view ") && c.contains(" author,body,")).toList();
    }

    /** The {@code gh api} calls that look up who wrote a PR, in order: every one but the CI check-suites reads. */
    private static List<String> apiCalls(List<String> calls) {
        return calls.stream().filter(c -> c.startsWith("api ") && !c.contains("/check-suites")).toList();
    }

    /** A block up to and including its report line, without any log line printed after it. */
    private static String throughReport(String block) {
        return block.substring(0, block.indexOf('\n', block.indexOf("Report: ")) + 1);
    }

    /** The per-PR {@code gh pr view} calls for a GitHub fact, in order. */
    private static List<String> factViews(List<String> calls) {
        return calls.stream().filter(c -> c.startsWith("pr view ") && (c.contains(" additions,")
                || c.contains(" headRefOid,") || c.contains(" comments "))).toList();
    }

    private static List<String> callsSince(long before) throws IOException {
        try (var lines = Files.lines(CALLS_LOG)) {
            return lines.skip(before).filter(l -> !l.startsWith("sleep-pid ")).toList();
        }
    }

    /** The lines of one PR's block, from its header to the next blank line. */
    static String block(List<String> stdout, int pr) {
        int start = stdout.indexOf("PR #" + pr + " - blast radius - kind, blast radius - reach, test adequacy");
        assertTrue(start >= 0, "no block for PR #" + pr + " in " + stdout);
        StringBuilder block = new StringBuilder();
        for (int i = start; i < stdout.size() && !stdout.get(i).isEmpty(); i++) {
            block.append(stdout.get(i)).append('\n');
        }
        return block.toString();
    }

    private static long ghCalls() throws IOException {
        if (!Files.exists(CALLS_LOG)) {
            return 0;
        }
        try (var lines = Files.lines(CALLS_LOG)) {
            return lines.count();
        }
    }
}
