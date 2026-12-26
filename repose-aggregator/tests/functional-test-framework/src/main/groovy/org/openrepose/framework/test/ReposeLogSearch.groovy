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
package org.openrepose.framework.test

import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.regex.Pattern

class ReposeLogSearch {
    final String logFileLocation

    ReposeLogSearch(String logFileLocation) {
        this.logFileLocation = logFileLocation
    }

    List<String> searchByString(String searchString) {
        findLines(Pattern.compile(searchString))
    }

    private List<String> findLines(Pattern pattern) {
        def matches = []
        new File(logFileLocation).eachLine { line ->
            if (pattern.matcher(line).find()) matches << line
        }
        matches
    }

    List<String> awaitByString(String searchString, int atLeast = 1, long duration = 3,
                               TimeUnit timeUnit = TimeUnit.SECONDS) throws TimeoutException {
        def pattern = Pattern.compile(searchString)
        long deadline = System.nanoTime() + timeUnit.toNanos(duration)
        while (true) {
            try {
                def matches = findLines(pattern)
                if (matches.size() >= atLeast) return matches
            } catch (FileNotFoundException ignored) {
                // The server may still be starting or rotating the log.
            }
            long remaining = deadline - System.nanoTime()
            if (remaining <= 0) {
                throw new TimeoutException("Expected $atLeast lines matching $pattern in $logFileLocation")
            }
            TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(100)))
        }
    }

    void cleanLog() {
        def file = new File(logFileLocation)
        if (file.isFile() && file.canWrite()) file.text = ''
    }
}
