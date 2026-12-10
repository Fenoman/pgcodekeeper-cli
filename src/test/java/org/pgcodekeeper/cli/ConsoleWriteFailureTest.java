/*******************************************************************************
 * Copyright 2017-2026 TAXTELECOM, LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *******************************************************************************/
package org.pgcodekeeper.cli;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.pgcodekeeper.cli.localizations.Messages;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A result printed to a standard output that cannot be written fails the run.
 *
 * <p>Why. Without {@code -o} the script goes to standard output, and a shell
 * redirect makes that a file. {@link PrintStream} keeps write failures to
 * itself, so a full disk under the redirect leaves a truncated script behind
 * a run that exits 0.
 *
 * <p>What it checks. Every mode that prints its result runs twice with the
 * same arguments: with a healthy standard output, where it must succeed and
 * print the result, and with one whose writes fail, where it must fail and
 * say so on standard error.
 */
class ConsoleWriteFailureTest {

    @TempDir
    private Path dir;

    enum Mode {
        DIFF, GRAPH
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void aConsoleOutputThatCannotBeWrittenFailsTheRun(Mode mode) throws Exception {
        String[] args = args(mode);

        var printed = new ByteArrayOutputStream();
        CliResult healthy = run(args, printed);
        Assertions.assertTrue(healthy.success(),
                () -> "the same run must succeed when standard output can be written, got:\n"
                        + healthy.errors());
        Assertions.assertTrue(printed.toString(StandardCharsets.UTF_8).contains("public.t"),
                () -> "and it must print its result, got:\n" + printed.toString(StandardCharsets.UTF_8));

        CliResult failed = run(args, new FailingStream());
        Assertions.assertFalse(failed.success(),
                "a result that could not be printed must fail the run");
        Assertions.assertTrue(failed.errors().contains(Messages.Main_console_write_failed),
                () -> "and the run must say so on standard error, got:\n" + failed.errors());
    }

    private String[] args(Mode mode) throws IOException {
        String oldSrc = Files.writeString(dir.resolve("old.sql"),
                "CREATE TABLE public.t (id integer);\n").toString();
        String newSrc = Files.writeString(dir.resolve("new.sql"),
                "CREATE TABLE public.t (id integer, name text);\n").toString();
        return switch (mode) {
            case DIFF -> new String[] {"-s", newSrc, "-t", oldSrc};
            case GRAPH -> new String[] {"--mode", "graph", newSrc};
        };
    }

    private static CliResult run(String[] args, OutputStream stdout) throws IOException {
        PrintStream oldOut = System.out;
        PrintStream oldErr = System.err;
        try (PrintStream out = new PrintStream(stdout, true, StandardCharsets.UTF_8);
             ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
             PrintStream err = new PrintStream(errBytes, true, StandardCharsets.UTF_8)) {
            System.setOut(out);
            System.setErr(err);

            boolean success = Application.process(args);

            err.flush();
            return new CliResult(success, errBytes.toString(StandardCharsets.UTF_8));
        } finally {
            System.setOut(oldOut);
            System.setErr(oldErr);
        }
    }

    private record CliResult(boolean success, String errors) {
    }

    /**
     * A redirect target as a full disk leaves it: every write fails.
     */
    private static final class FailingStream extends OutputStream {

        @Override
        public void write(int b) throws IOException {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            throw new IOException("injected write failure");
        }
    }
}
