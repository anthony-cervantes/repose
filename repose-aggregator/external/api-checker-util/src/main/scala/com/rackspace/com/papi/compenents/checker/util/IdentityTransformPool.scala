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

import javax.xml.transform.{Transformer, TransformerFactory}

import org.apache.commons.pool.BasePoolableObjectFactory
import org.apache.commons.pool.impl.SoftReferenceObjectPool

object IdentityTransformPool extends Instrumented {
  // Use Xalan for identity transforms to avoid an EE license check.
  private val tf = TransformerFactory.newInstance("org.apache.xalan.xsltc.trax.TransformerFactoryImpl", getClass.getClassLoader)
  private val pool = new SoftReferenceObjectPool[Transformer](new IdentityTransformerFactory(tf))
  registerPoolMetrics(pool)

  def borrowTransformer: Transformer = pool.borrowObject()
  def returnTransformer (transformer: Transformer): Unit = pool.returnObject(transformer)
  def numActive: Int = pool.getNumActive
  def numIdle: Int = pool.getNumIdle
}

private class IdentityTransformerFactory(tf: TransformerFactory) extends BasePoolableObjectFactory[Transformer] {
  override def makeObject() = tf.newTransformer()
  override def validateObject(transformer: Transformer): Boolean = transformer != null
  override def passivateObject(transformer: Transformer): Unit = transformer.reset()
}
