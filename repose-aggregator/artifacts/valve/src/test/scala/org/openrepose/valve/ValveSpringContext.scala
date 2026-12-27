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

import org.apache.commons.lang3.reflect.FieldUtils
import org.openrepose.core.spring.CoreSpringProvider
import org.scalatest.{BeforeAndAfterAll, Suite}
import org.springframework.context.ConfigurableApplicationContext

trait ValveSpringContext extends BeforeAndAfterAll { this: Suite =>
  protected val provider: CoreSpringProvider = CoreSpringProvider.getInstance()

  protected def configRoot: String = "/config/root"

  override protected def beforeAll(): Unit = {
    super.beforeAll()
    provider.initializeCoreContext(configRoot, false)
  }

  override protected def afterAll(): Unit = {
    try provider.getCoreContext.asInstanceOf[ConfigurableApplicationContext].close()
    finally {
      // Tests run several independently configured Valve instances in one JVM.
      FieldUtils.writeField(provider, "configured", false, true)
      FieldUtils.writeField(provider, "coreContext", null, true)
      super.afterAll()
    }
  }
}
