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

import java.io.BufferedWriter;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UnsupportedEncodingException;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.UnsupportedCharsetException;

/**
 * Opens the files a run writes its result to: a migration script, a
 * dependency list, a batch output.
 *
 * <p>Why. A {@link java.io.PrintWriter} keeps a failed write or close to
 * itself. A full disk, a quota or a network file system failing on close
 * would leave a truncated file behind a run that exits 0.
 *
 * <p>What it does. Returns a plain {@link Writer}, which passes the
 * {@link IOException} to the caller, and the run fails.
 */
final class OutputFiles {

    /**
     * Opens the stream of one output file.
     */
    @FunctionalInterface
    interface Opener {

        OutputStream open(String target) throws IOException;
    }

    /**
     * Creates the file or truncates an existing one.
     */
    static final Opener FILES = FileOutputStream::new;

    private OutputFiles() {
    }

    /**
     * Opens a buffered writer over the stream of an output file.
     * <p>
     * The charset is resolved before the stream is opened, so an unknown
     * charset leaves no file behind.
     *
     * @param opener      opens the stream
     * @param target      output file
     * @param charsetName charset of the written text
     * @return writer of the output file
     * @throws UnsupportedEncodingException if the charset is unknown
     * @throws IOException                  if the file cannot be opened
     */
    static Writer open(Opener opener, String target, String charsetName) throws IOException {
        Charset charset;
        try {
            charset = Charset.forName(charsetName);
        } catch (IllegalCharsetNameException | UnsupportedCharsetException e) {
            throw new UnsupportedEncodingException(charsetName);
        }
        return new BufferedWriter(new OutputStreamWriter(opener.open(target), charset));
    }
}
