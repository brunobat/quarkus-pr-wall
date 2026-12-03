package io.quarkus.prreview.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.List;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.quarkus.test.junit.QuarkusTest;
import picocli.CommandLine;

/**
 * Parses the command with the Quarkus picocli factory, so defaults come from the real configuration through CDI,
 * and checks what {@code call()} will work on, without running it. Usage errors are run through the top command as
 * {@code main} runs them: each stops before any PR is looked at.
 */
@QuarkusTest
class ReviewCommandParseTest {

    @Inject
    CommandLine.IFactory factory;

    @Test
    void defaultsToTheConfiguredDirectory() {
        ReviewCommand command = new ReviewCommand();
        new CommandLine(command, factory).parseArgs("5");
        assertEquals(Path.of("reports"), command.reportDir());
    }

    @Test
    void optionOverridesTheConfiguredDirectory() {
        ReviewCommand command = new ReviewCommand();
        new CommandLine(command, factory).parseArgs("5", "--output-dir", "out/r");
        assertEquals(Path.of("out/r"), command.reportDir());
    }

    @Test
    void duplicatePrsAreKeptOnceInFirstSeenOrder() {
        ReviewCommand command = new ReviewCommand();
        new CommandLine(command, factory).parseArgs("5", "7", "5", "3", "7");
        assertEquals(List.of(5, 7, 3), List.copyOf(command.uniquePrs()));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "review                      | <pr>",
            "review abc                  | abc",
            "review 0                    | Invalid PR number: 0",
            "review 1 --bogus            | --bogus",
            "review 1 --output-dir EMPTY | --output-dir must not be empty" })
    void badArgumentsAreAUsageError(String args, String expected) {
        // EMPTY stands for an empty argument.
        Run run = run(args.replace("EMPTY", "").split(" ", -1));

        assertEquals(2, run.exitCode(), run.err());
        assertTrue(run.err().contains(expected), run.err());
        assertTrue(run.out().isEmpty(), run.out());
    }

    @Test
    void helpShowsTheConfiguredOutputDir() {
        Run run = run("review", "--help");

        assertEquals(0, run.exitCode(), run.err());
        // picocli wraps long help lines, so compare with whitespace collapsed
        assertTrue(run.out().replaceAll("\\s+", " ").contains("Default: reports."), run.out());
    }

    @Test
    void subcommandPrintsTheVersion() {
        Run run = run("review", "-V");

        assertEquals(0, run.exitCode(), run.err());
        assertTrue(run.out().contains("pr-review 1.0.0-SNAPSHOT"), run.out());
    }

    private record Run(int exitCode, String out, String err) {
    }

    private Run run(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandLine commandLine = new CommandLine(PrReviewCommand.class, factory)
                .setOut(new PrintWriter(out))
                .setErr(new PrintWriter(err));
        int exitCode = commandLine.execute(args);
        return new Run(exitCode, out.toString(), err.toString());
    }
}
