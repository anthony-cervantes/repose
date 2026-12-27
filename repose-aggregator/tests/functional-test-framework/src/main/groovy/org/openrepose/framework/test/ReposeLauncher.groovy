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

import org.apache.http.client.methods.RequestBuilder
import org.apache.http.impl.client.HttpClients

import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

abstract class ReposeLauncher {

    protected Process process

    abstract void start()

    abstract void stop()

    boolean isUp() {
        this.process?.isAlive() ?: false
    }

    def static MAX_STARTUP_TIME = 120

    static void awaitCondition(long timeoutSeconds, long intervalSeconds = 1, Closure<Boolean> ready) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        while (!ready()) {
            long remaining = deadline - System.nanoTime()
            if (remaining <= 0) {
                throw new TimeoutException("Repose did not become ready within ${timeoutSeconds}s")
            }
            TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.SECONDS.toNanos(intervalSeconds)))
        }
    }

    def waitForNon500FromUrl(url, int timeoutInSeconds = MAX_STARTUP_TIME, int intervalInSeconds = 2) {

        waitForResponseCodeFromUrl(url, timeoutInSeconds, intervalInSeconds) { code -> code < 500 }
    }

    def waitForDesiredResponseCodeFromUrl(url, desiredCodes, timeoutInSeconds = MAX_STARTUP_TIME, int intervalInSeconds = 2) {

        waitForResponseCodeFromUrl(url, timeoutInSeconds, intervalInSeconds) { code -> code in desiredCodes }
    }

    def waitForResponseCodeFromUrl(url, timeoutInSeconds, int intervalInSeconds, isResponseAcceptable) {

        print("\n\nWaiting for repose to start at ${url} \n\n")
        HttpClients.custom().disableRedirectHandling().build().withCloseable { client ->
            awaitCondition(timeoutInSeconds, intervalInSeconds) {
                try {
                    client.execute(RequestBuilder.get(url).build()).withCloseable { response ->
                        isResponseAcceptable(response.statusLine.statusCode)
                    }
                } catch (IOException ignored) {
                    false
                }
            }
        }
        println()
    }
}
