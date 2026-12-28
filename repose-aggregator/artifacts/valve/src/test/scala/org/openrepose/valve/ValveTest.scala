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
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}
import java.util.function.Supplier

import com.typesafe.config.ConfigFactory
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.valve.spring.ValveRunner
import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner
import org.springframework.context.support.GenericApplicationContext

import scala.concurrent.{Await, Future}
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._
import scala.jdk.CollectionConverters._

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

  private def configuredValve(core: GenericApplicationContext, runner: ValveRunner): Valve = {
    val valve = new Valve()
    valve.valveContext.setParent(core)
    val factory: Supplier[ValveRunner] = () => runner
    valve.valveContext.registerBean(classOf[ValveRunner], factory)
    valve.valveContext.refresh()
    valve
  }

  test("a node reload leaves the Valve running and core shutdown waits for the runner") {
    val core = new GenericApplicationContext()
    core.refresh()
    val order = new ConcurrentLinkedQueue[String]()
    core.getDefaultListableBeanFactory.registerDisposableBean("service", () => {
      order.add("core")
      ()
    })
    val started = new CountDownLatch(1)
    val valve = configuredValve(core, new ValveRunner(mock(classOf[ConfigurationService]), null, null) {
      override def run(testMode: Boolean): Int = {
        started.countDown()
        try super.run(testMode)
        finally order.add("runner")
      }
    })

    try {
      val result = Future(valve.run(testMode = false))
      started.await(10, TimeUnit.SECONDS) shouldBe true

      val node = new GenericApplicationContext(core)
      node.refresh()
      node.close()
      valve.valveContext.isActive shouldBe true
      result.isCompleted shouldBe false

      core.close()
      Await.result(result, 10.seconds) shouldBe 0
      valve.valveContext.isActive shouldBe false
      order.asScala.toList shouldBe List("runner", "core")
    } finally {
      valve.shutdown()
      core.close()
    }
  }

  test("a core that closed during startup cannot leave the runner waiting") {
    val core = new GenericApplicationContext()
    core.refresh()
    val valve = configuredValve(core, new ValveRunner(null, null, null) {
      override def run(testMode: Boolean): Int = fail("core already closed")
    })
    core.close()
    valve.run(testMode = false) shouldBe 0
    valve.valveContext.isActive shouldBe false
  }

  test("a failed run closes the Valve and leaves the core to its owner") {
    val core = new GenericApplicationContext()
    core.refresh()
    val failure = new IllegalStateException("failed to start")
    val valve = configuredValve(core, new ValveRunner(null, null, null) {
      override def run(testMode: Boolean): Int = throw failure
    })
    try {
      intercept[IllegalStateException](valve.run(testMode = false)) shouldBe failure
      valve.valveContext.isActive shouldBe false
      core.isActive shouldBe true
      valve.shutdown()
    } finally core.close()
  }
}
