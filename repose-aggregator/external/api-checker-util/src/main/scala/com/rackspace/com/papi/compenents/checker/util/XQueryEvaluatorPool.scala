/***
 *   Copyright 2017 Rackspace US, Inc.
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

import net.sf.saxon.s9api.{XQueryEvaluator, XQueryExecutable}
import org.apache.commons.pool.BasePoolableObjectFactory
import org.apache.commons.pool.impl.SoftReferenceObjectPool

object XQueryEvaluatorPool extends Instrumented {
  private val evaluators = new ConcurrentHashMap[String, SoftReferenceObjectPool[XQueryEvaluator]]()

  def borrowEvaluator(expression: String, exec: XQueryExecutable): XQueryEvaluator =
    evaluators.computeIfAbsent(expression, key => {
      val pool = new SoftReferenceObjectPool[XQueryEvaluator](new BasePoolableObjectFactory[XQueryEvaluator] {
        override def makeObject(): XQueryEvaluator = exec.load()
        override def validateObject(value: XQueryEvaluator): Boolean = value != null
      })
      registerPoolMetrics(pool, key)
      pool
    }).borrowObject()

  def returnEvaluator(expression: String, evaluator: XQueryEvaluator): Unit =
    evaluators.get(expression).returnObject(evaluator)

  def numActive(expression: String): Int = evaluators.get(expression).getNumActive
  def numIdle(expression: String): Int = evaluators.get(expression).getNumIdle
}
