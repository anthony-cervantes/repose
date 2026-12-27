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
import javax.xml.validation.{Schema, Validator}

import org.apache.commons.pool.BasePoolableObjectFactory
import org.apache.commons.pool.impl.SoftReferenceObjectPool

private object SchemaPool {
  // HE does not include the schema implementation. In EE, check subclasses too.
  val saxonSchema: Option[Class[?]] =
    try Some(Class.forName("com.saxonica.ee.jaxp.SchemaReference", false, getClass.getClassLoader))
    catch { case _: ClassNotFoundException => None }
}

// Saxon validators and handlers must be created per use. Only pooled validators
// support the Xerces feature configured on borrow.
private[util] abstract class SchemaPool[T <: AnyRef](create: Schema => T) extends Instrumented {
  private val pools = new ConcurrentHashMap[Schema, SoftReferenceObjectPool[T]]()

  protected def configure(value: T): Unit = ()
  protected def reset(value: T): Unit = ()

  private def pool(schema: Schema): SoftReferenceObjectPool[T] =
    pools.computeIfAbsent(schema, key => {
      val pool = new SoftReferenceObjectPool[T](new BasePoolableObjectFactory[T] {
        override def makeObject(): T = create(key)
        override def validateObject(value: T): Boolean = value != null
        override def passivateObject(value: T): Unit = reset(value)
      })
      registerPoolMetrics(pool, Integer.toHexString(key.hashCode()))
      pool
    })

  private def reusable(schema: Schema): Boolean = !SchemaPool.saxonSchema.exists(_.isInstance(schema))

  protected def borrow(schema: Schema): T = {
    if (!reusable(schema)) return create(schema)
    val value = pool(schema).borrowObject()
    configure(value)
    value
  }

  protected def release(schema: Schema, value: T): Unit =
    if (reusable(schema)) pool(schema).returnObject(value)

  def numActive(schema: Schema): Int = if (reusable(schema)) pool(schema).getNumActive else 0
  def numIdle(schema: Schema): Int = if (reusable(schema)) pool(schema).getNumIdle else 0
}

object ValidatorPool extends SchemaPool[Validator](_.newValidator()) {
  override protected def configure(validator: Validator): Unit =
    validator.setFeature("http://apache.org/xml/features/validation/schema/element-default", true)

  override protected def reset(validator: Validator): Unit = validator.reset()

  def borrowValidator(schema: Schema): Validator = borrow(schema)
  def returnValidator(schema: Schema, validator: Validator): Unit = release(schema, validator)
}
