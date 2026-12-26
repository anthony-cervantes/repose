// SPDX-License-Identifier: Apache-2.0
package org.openrepose.filters.uristripper.jsonpath

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.JsonNodeFactory
import org.junit.Assert.{assertFalse, assertTrue}
import org.junit.Test

class ComparisonOperatorsTest {
  private val factory = JsonNodeFactory.instance

  private def numbers(value: Int): List[JsonNode] = List(
    factory.numberNode(value), factory.numberNode(value.toLong),
    factory.numberNode(value.toFloat), factory.numberNode(value.toDouble),
    factory.numberNode(BigInt(value).bigInteger), factory.numberNode(BigDecimal(value).bigDecimal))

  @Test
  def ordersEveryPairOfNumericTypes(): Unit = {
    for (left <- numbers(1); right <- numbers(1)) {
      assertTrue(EqOperator(left, right))
      assertFalse(LessOperator(left, right))
    }
    for (left <- numbers(1); right <- numbers(2)) {
      assertTrue(LessOperator(left, right))
      assertTrue(GreaterOperator(right, left))
      assertFalse(EqOperator(left, right))
    }
  }

  @Test
  def keepsArbitraryPrecisionForLargeIntegersAndFractions(): Unit = {
    val integer = factory.numberNode(BigInt("9007199254740993").bigInteger)
    val rounded = factory.numberNode(9007199254740992.0)
    val fraction = factory.numberNode(BigDecimal("9007199254740993.01").bigDecimal)
    assertTrue(GreaterOperator(integer, rounded))
    assertTrue(LessOperator(rounded, integer))
    assertTrue(LessOperator(integer, fraction))
    assertFalse(EqOperator(integer, factory.textNode(integer.asText())))
  }
}
