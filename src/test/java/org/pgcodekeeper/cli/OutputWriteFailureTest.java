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
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * A result file that could not be written fails the run.
 *
 * <p>Why. A full disk, a quota or a network file system failing on close
 * leaves a truncated file. A run that exits 0 over it hands the caller a
 * migration script with its tail missing, and nothing downstream can tell.
 *
 * <p>What it checks. Every mode that writes to {@code -o} runs twice with the
 * same arguments:
 * <ul>
 * <li>into memory, where it must succeed with the expected content. This
 * proves the arguments are valid and the output goes through the opener.</li>
 * <li>into a stream that fails, where it must fail and name the failure.</li>
 * </ul>
 */
class OutputWriteFailureTest {

    private static final String WRITE_FAILURE = "injected write failure";
    private static final String CLOSE_FAILURE = "injected close failure";

    @TempDir
    private Path dir;

    enum Mode {
        DIFF, GRAPH, BATCH
    }

    enum Failure {
        WRITE, CLOSE
    }

    static Stream<Arguments> cases() {
        return Stream.of(Mode.values())
                .flatMap(mode -> Stream.of(Failure.values()).map(failure -> Arguments.of(mode, failure)));
    }

    @ParameterizedTest(name = "{0}, failing {1}")
    @MethodSource("cases")
    void anOutputThatCannotBeWrittenFailsTheRun(Mode mode, Failure failure) throws Exception {
        String[] args = args(mode);

        var kept = new ConcurrentHashMap<String, ByteArrayOutputStream>();
        CliResult healthy = run(args, target -> kept.computeIfAbsent(target, t -> new ByteArrayOutputStream()));
        Assertions.assertTrue(healthy.success(),
                () -> "the same run must succeed when its output can be written, got:\n" + healthy.output());
        Assertions.assertTrue(written(kept).contains("public.t"),
                () -> "and its output must go through the opener, got: " + kept.keySet());

        CliResult failed = run(args, target -> new FailingStream(failure));
        Assertions.assertFalse(failed.success(), "an output that could not be written must fail the run");
        String reason = failure == Failure.WRITE ? WRITE_FAILURE : CLOSE_FAILURE;
        Assertions.assertTrue(failed.output().contains(reason),
                () -> "and the run must name the failure, got:\n" + failed.output());
    }

    private String[] args(Mode mode) throws IOException {
        String oldSrc = Files.writeString(dir.resolve("old.sql"),
                "CREATE TABLE public.t (id integer);\n").toString();
        String newSrc = Files.writeString(dir.resolve("new.sql"),
                "CREATE TABLE public.t (id integer, name text);\n").toString();
        String out = dir.resolve("out.sql").toString();
        return switch (mode) {
            case DIFF -> new String[] {"-s", newSrc, "-t", oldSrc, "-o", out};
            case GRAPH -> new String[] {"--mode", "graph", "-o", out, newSrc};
            case BATCH -> {
                Path manifest = Files.writeString(dir.resolve("manifest.json"), """
                        {
                          "common": [%s, %s, %s, %s],
                          "outputs": [{"name": "only", "args": [%s, %s]}]
                        }
                        """.formatted(json("-s"), json(newSrc), json("-t"), json(oldSrc),
                        json("-o"), json(out)));
                yield new String[] {"--mode", "BATCH", "--batch-manifest", manifest.toString()};
            }
        };
    }

    private static String written(Map<String, ByteArrayOutputStream> kept) {
        var sb = new StringBuilder();
        kept.values().forEach(stream -> sb.append(stream.toString(StandardCharsets.UTF_8)));
        return sb.toString();
    }

    private static String json(String value) {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    private static CliResult run(String[] args, OutputFiles.Opener outputs) throws IOException {
        PrintStream oldOut = System.out;
        PrintStream oldErr = System.err;
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             PrintStream ps = new PrintStream(baos, true, StandardCharsets.UTF_8)) {
            System.setOut(ps);
            System.setErr(ps);

            boolean success = Application.process(args, outputs);

            ps.flush();
            return new CliResult(success, baos.toString(StandardCharsets.UTF_8));
        } finally {
            System.setOut(oldOut);
            System.setErr(oldErr);
        }
    }

    private record CliResult(boolean success, String output) {
    }

    /**
     * A file stream as a full disk or a failing network file system leaves it:
     * either every write fails, or the writes pass and the close fails.
     */
    private static final class FailingStream extends OutputStream {

        private final Failure failure;

        FailingStream(Failure failure) {
            this.failure = failure;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (failure == Failure.WRITE) {
                throw new IOException(WRITE_FAILURE);
            }
        }

        @Override
        public void close() throws IOException {
            if (failure == Failure.CLOSE) {
                throw new IOException(CLOSE_FAILURE);
            }
        }
    }
}
