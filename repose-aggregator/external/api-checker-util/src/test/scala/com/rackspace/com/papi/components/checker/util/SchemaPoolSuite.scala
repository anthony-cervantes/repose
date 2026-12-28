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

import javax.xml.validation.SchemaFactory

import com.codahale.metrics.MetricRegistry
import org.junit.runner.RunWith
import org.scalatest.funsuite.AnyFunSuite
import org.scalatestplus.junit.JUnitRunner
import org.xml.sax.helpers.DefaultHandler

@RunWith(classOf[JUnitRunner])
class SchemaPoolSuite extends AnyFunSuite {
  private def newSchema() = SchemaFactory.newInstance(
    "http://www.w3.org/XML/XMLSchema/v1.1",
    "org.apache.xerces.jaxp.validation.XMLSchema11Factory",
    getClass.getClassLoader
  ).newSchema()

  test("Xerces validators are reset before the next use and expose live pool counts") {
    val schema = newSchema()
    val validator = ValidatorPool.borrowValidator(schema)
    val name = ValidatorPool.getRegistryClassName(ValidatorPool.getClass)
    def gauge(kind: String) = Instrumented.metricRegistry.getGauges
      .get(MetricRegistry.name(name, kind, Integer.toHexString(schema.hashCode()))).getValue

    assert(gauge("Active") == 1)
    assert(gauge("Idle") == 0)
    validator.setErrorHandler(new DefaultHandler)
    ValidatorPool.returnValidator(schema, validator)
    assert(gauge("Active") == 0)
    assert(gauge("Idle") == 1)

    val next = ValidatorPool.borrowValidator(schema)
    try {
      assert(next.getErrorHandler == null)
      assert(next.getFeature("http://apache.org/xml/features/validation/schema/element-default"))
      assert(ValidatorPool.numActive(schema) == 1)
      assert(ValidatorPool.numIdle(schema) == 0)
    } finally ValidatorPool.returnValidator(schema, next)
  }

  test("handlers have independent per-schema pools, separate from validators") {
    val first = newSchema()
    val second = newSchema()
    val handler = ValidatorHandlerPool.borrowValidatorHandler(first)
    try {
      assert(ValidatorHandlerPool.numActive(first) == 1)
      assert(ValidatorHandlerPool.numActive(second) == 0)
      assert(ValidatorPool.numActive(first) == 0)
    } finally ValidatorHandlerPool.returnValidatorHandler(first, handler)
    assert(ValidatorHandlerPool.numActive(first) == 0)
    assert(ValidatorHandlerPool.numIdle(first) == 1)
  }
}
