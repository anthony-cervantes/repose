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
package org.openrepose.valve

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

import com.typesafe.config.ConfigFactory
import org.junit.runner.RunWith
import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner

@RunWith(classOf[JUnitRunner])
class ValveTest extends AnyFunSuite with Matchers {
  private val config = ConfigFactory.load("valve-config.conf")

  private def shortCircuit(args: String*): String = {
    val output = new ByteArrayOutputStream()
    val status = Console.withOut(output) {
      Console.withErr(output) {
        new Valve().execute(args.toArray, config)
      }
    }
    status shouldBe 1
    output.toString(UTF_8)
  }

  test("--help prints usage") {
    shortCircuit("--help") should include("Usage: java -jar repose.jar [options]")
  }

  test("--version prints the Valve and Jetty versions") {
    val version = config.getString("myVersion")
    val jetty = config.getString("jettyVersion")
    shortCircuit("--version") should include(s"Repose Valve: $version on Jetty $jetty")
  }

  test("--show-ssl-params lists enabled and available protocols and ciphers") {
    val output = shortCircuit("--show-ssl-params")
    for (scope <- Seq("Default enabled", "All available"); kind <- Seq("Protocols", "Ciphers")) {
      output should include(s"$scope SSL $kind:")
    }
  }

  test("--config-file rejects a missing configuration directory") {
    val parent = Files.createTempDirectory("valve-config")
    try {
      val missing = parent.resolve("missing")
      shortCircuit("--config-file", missing.toString) should include(s"Unable to read from directory: $missing")
    } finally Files.delete(parent)
  }
}
