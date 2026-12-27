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

import java.util.concurrent.ConcurrentHashMap
import javax.xml.namespace.NamespaceContext
import javax.xml.xpath.XPathExpression

import org.apache.commons.pool.BasePoolableObjectFactory
import org.apache.commons.pool.impl.SoftReferenceObjectPool

object XPathExpressionPool extends Instrumented {
  private val pools = new ConcurrentHashMap[(String, NamespaceContext, Int), SoftReferenceObjectPool[XPathExpression]]()

  private def pool(expression: String, nc: NamespaceContext, version: Int): SoftReferenceObjectPool[XPathExpression] =
    pools.computeIfAbsent((expression, nc, version), _ => {
      val pool = new SoftReferenceObjectPool[XPathExpression](new BasePoolableObjectFactory[XPathExpression] {
        override def makeObject(): XPathExpression = {
          val xpath = if (version == 10) {
            new org.apache.xpath.jaxp.XPathFactoryImpl().newXPath()
          } else {
            val evaluator = new net.sf.saxon.xpath.XPathFactoryImpl().newXPath()
            evaluator.asInstanceOf[net.sf.saxon.xpath.XPathEvaluator].getStaticContext.setXPathLanguageLevel(version)
            evaluator
          }
          xpath.setNamespaceContext(nc)
          VarXPathExpression.compile(xpath, expression)
        }
        override def validateObject(value: XPathExpression): Boolean = value != null
      })
      registerPoolMetrics(pool, s"$expression ($version)")
      pool
    })

  def borrowExpression(expression: String, nc: NamespaceContext, version: Int): XPathExpression =
    pool(expression, nc, version).borrowObject()

  def returnExpression(expression: String, nc: NamespaceContext, version: Int, value: XPathExpression): Unit =
    pool(expression, nc, version).returnObject(value)

  def numActive(expression: String, nc: NamespaceContext, version: Int): Int = pool(expression, nc, version).getNumActive
  def numIdle(expression: String, nc: NamespaceContext, version: Int): Int = pool(expression, nc, version).getNumIdle
}
