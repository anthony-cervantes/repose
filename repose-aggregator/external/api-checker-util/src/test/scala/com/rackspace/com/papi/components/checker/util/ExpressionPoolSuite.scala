/***
 *   Copyright 2014 Rackspace US, Inc.
 *
 *   Licensed under the Apache License, Version 2.0 (the "License");
 *   you may not use this file except in compliance with the License.
 *   You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *   Unless required by applicable law or agreed to in writing, software
 *   distributed under the License is distributed on an "AS IS" BASIS,
 *   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *   See the License for the specific language governing permissions and
 *   limitations under the License.
 */
package com.rackspace.com.papi.components.checker.util

import java.io.StringReader
import java.util.concurrent.{Callable, CountDownLatch, Executors, TimeUnit}

import com.codahale.metrics.MetricRegistry
import net.sf.saxon.s9api.Processor
import org.junit.runner.RunWith
import org.scalatest.funsuite.AnyFunSuite
import org.scalatestplus.junit.JUnitRunner
import org.xml.sax.InputSource

@RunWith(classOf[JUnitRunner])
class ExpressionPoolSuite extends AnyFunSuite {
  test("XPath pools separate versions and namespaces even when the expression is identical") {
    val expression = "string(/p:x)"
    val first = ImmutableNamespaceContext(Map("p" -> "urn:first"))
    val second = ImmutableNamespaceContext(Map("p" -> "urn:second"))
    val cases = Seq((first, 10, "value"), (first, 20, "value"), (second, 20, ""))
    cases.foreach { case (ns, version, expected) =>
      val xpath = XPathExpressionPool.borrowExpression(expression, ns, version)
      try {
        val document = new InputSource(new StringReader("""<x xmlns="urn:first">value</x>"""))
        assert(xpath.evaluate(document) == expected)
        assert(XPathExpressionPool.numActive(expression, ns, version) == 1)
      } finally XPathExpressionPool.returnExpression(expression, ns, version, xpath)
    }
    cases.foreach { case (ns, version, _) =>
      assert(XPathExpressionPool.numActive(expression, ns, version) == 0)
      assert(XPathExpressionPool.numIdle(expression, ns, version) == 1)
    }
  }

  test("concurrent first use shares one XQuery pool and one live gauge") {
    val query = "19 + 23"
    val exec = new Processor(false).newXQueryCompiler().compile(query)
    val pool = XQueryEvaluatorPool
    val name = MetricRegistry.name(pool.getRegistryClassName(pool.getClass), "Active", query)
    val threads = Executors.newFixedThreadPool(4)
    val ready = new CountDownLatch(4)
    val start = new CountDownLatch(1)
    val borrowed = new CountDownLatch(4)
    val release = new CountDownLatch(1)
    try {
      val tasks = (1 to 4).map { _ =>
        threads.submit(new Callable[String] {
          override def call(): String = {
            ready.countDown()
            assert(start.await(10, TimeUnit.SECONDS))
            val evaluator = pool.borrowEvaluator(query, exec)
            try {
              borrowed.countDown()
              assert(release.await(10, TimeUnit.SECONDS))
              evaluator.evaluateSingle().getStringValue
            } finally pool.returnEvaluator(query, evaluator)
          }
        })
      }
      assert(ready.await(10, TimeUnit.SECONDS))
      start.countDown()
      assert(borrowed.await(10, TimeUnit.SECONDS))
      assert(pool.numActive(query) == 4)
      val gauge = Instrumented.metricRegistry.getGauges.get(name)
      assert(gauge.getValue == 4)
      assert(pool.gaugeOrAdd(name)(-1) eq gauge)
      release.countDown()
      tasks.foreach(task => assert(task.get(10, TimeUnit.SECONDS) == "42"))
      assert(gauge.getValue == 0)
      assert(pool.numIdle(query) == 4)
    } finally {
      start.countDown()
      release.countDown()
      threads.shutdownNow()
    }
  }
}
