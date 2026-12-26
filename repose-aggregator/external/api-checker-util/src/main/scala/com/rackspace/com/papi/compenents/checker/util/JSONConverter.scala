/***
 *   Copyright 2016 Rackspace US, Inc.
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

import com.fasterxml.jackson.databind.{JsonNode, ObjectMapper, ObjectReader, ObjectWriter}
import net.sf.saxon.om.Sequence
import net.sf.saxon.s9api.{Processor, QName, XdmAtomicValue}

import scala.util.Using

object JSONConverter {
  // Readers and writers are immutable and can be shared across requests.
  private val mapper = new ObjectMapper()
  private[checker] val reader: ObjectReader = mapper.readerFor(classOf[JsonNode])
  private[checker] val writer: ObjectWriter = mapper.writer()

  private val query = "/xq/load-json.xq"
  private lazy val executable = Using.resource(getClass.getResourceAsStream(query)) { source =>
    new Processor(false).newXQueryCompiler().compile(source)
  }

  /** Convert a Jackson tree to a Saxon sequence for XPath and XQuery evaluation. */
  def convert(node: JsonNode): Sequence = {
    val evaluator = XQueryEvaluatorPool.borrowEvaluator(query, executable)
    try {
      evaluator.setExternalVariable(new QName("__JSON__"), new XdmAtomicValue(writer.writeValueAsString(node)))
      evaluator.evaluate().getUnderlyingValue()
    } finally {
      XQueryEvaluatorPool.returnEvaluator(query, evaluator)
    }
  }
}
