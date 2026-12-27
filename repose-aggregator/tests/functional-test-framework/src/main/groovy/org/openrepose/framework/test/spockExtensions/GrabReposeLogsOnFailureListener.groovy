/*
 * _=_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_=
 * Repose
 * _-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-
 * Copyright (C) 2010 - 2015 Rackspace US, Inc.
 * _-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * =_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_=_
 */
package org.openrepose.framework.test.spockExtensions

import org.openrepose.framework.test.ReposeLogSearch
import org.openrepose.framework.test.TestProperties
import org.spockframework.runtime.AbstractRunListener
import org.spockframework.runtime.model.ErrorInfo
import org.spockframework.runtime.model.SpecInfo

import java.nio.charset.StandardCharsets

class GrabReposeLogsOnFailureListener extends AbstractRunListener {
    private static final int MAX_BYTES = 16 * 1024
    private File logFile

    @Override
    void beforeSpec(SpecInfo spec) {
        // The concrete suite owns the server, even for features inherited from another spec.
        logFile = new File(TestProperties.logFileFor(spec.reflection.canonicalName.replace('.', '/')))
        new ReposeLogSearch(logFile.path).cleanLog()
    }

    @Override
    void error(ErrorInfo error) {
        if (!logFile?.isFile() || !logFile.canRead()) return

        try {
            println("Repose log tail (full log at $logFile)")
            println(tail(logFile))
        } catch (IOException ex) {
            System.err.println("Could not read $logFile: $ex.message")
        }
    }

    // A parameterized failure must not copy the entire growing log into every test report.
    static String tail(File file) {
        try (def input = new RandomAccessFile(file, 'r')) {
            long end = input.length()
            int size = (int) Math.min(end, MAX_BYTES)
            input.seek(end - size)
            byte[] bytes = new byte[size]
            input.readFully(bytes)
            def text = new String(bytes, StandardCharsets.UTF_8)
            int newline = text.indexOf('\n')
            if (end > size && newline >= 0 && newline < text.size() - 1) {
                return text.substring(newline + 1)
            }
            return text
        }
    }
}
