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
import javax.xml.transform.{Templates, Transformer}

import net.sf.saxon.jaxp.TransformerImpl
import net.sf.saxon.serialize.MessageWarner
import org.apache.commons.pool.BasePoolableObjectFactory
import org.apache.commons.pool.impl.SoftReferenceObjectPool

object TransformPool extends Instrumented {
  private val pools = new ConcurrentHashMap[Templates, SoftReferenceObjectPool[Transformer]]()

  private def pool(templates: Templates): SoftReferenceObjectPool[Transformer] =
    pools.computeIfAbsent(templates, key => {
      val pool = new SoftReferenceObjectPool[Transformer](new XSLTransformerFactory(key))
      registerPoolMetrics(pool, Integer.toHexString(key.hashCode()))
      pool
    })

  def borrowTransformer(templates: Templates): Transformer = pool(templates).borrowObject()
  def returnTransformer(templates: Templates, transformer: Transformer): Unit = pool(templates).returnObject(transformer)
  def numActive(templates: Templates): Int = pool(templates).getNumActive
  def numIdle(templates: Templates): Int = pool(templates).getNumIdle
}

private class XSLTransformerFactory(templates: Templates) extends BasePoolableObjectFactory[Transformer] {
  override def makeObject(): Transformer = templates.newTransformer()

  override def validateObject(transformer: Transformer): Boolean = {
    // Match Xalan's handling of xsl:message.
    transformer match {
      case saxon: TransformerImpl => saxon.getUnderlyingController.setMessageEmitter(new MessageWarner)
      case _ =>
    }
    transformer != null
  }

  override def passivateObject(transformer: Transformer): Unit = transformer.reset()
}
