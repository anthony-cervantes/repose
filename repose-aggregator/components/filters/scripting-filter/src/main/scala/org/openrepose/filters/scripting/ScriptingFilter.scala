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
package org.openrepose.filters.scripting

import java.net.URL
import jakarta.inject.{Inject, Named}
import javax.script._
import jakarta.servlet._
import jakarta.servlet.http.{HttpServletRequest, HttpServletResponse}

import com.typesafe.scalalogging.StrictLogging
import org.openrepose.commons.config.manager.{UpdateFailedException, UpdateListener}
import org.openrepose.commons.utils.servlet.http._
import org.openrepose.core.filter.FilterConfigHelper
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.filters.scripting.config.ScriptingConfig
import org.python.core.Options

import scala.util.{Failure, Success, Try}

@Named
class ScriptingFilter @Inject()(configurationService: ConfigurationService)
  extends Filter with UpdateListener[ScriptingConfig] with StrictLogging {

  // Necessary for Jython, doesn't work with JSR223 without, fails silently!
  Options.importSite = false

  private final val DefaultConfig = "scripting.cfg.xml"

  private var configurationFile: String = _
  @volatile private var scriptRunner: Option[Bindings => AnyRef] = None

  override def init(filterConfig: FilterConfig): Unit = {
    configurationFile = new FilterConfigHelper(filterConfig).getFilterConfig(DefaultConfig)
    logger.info("Initializing filter using config " + configurationFile)
    val xsdURL: URL = getClass.getResource("/META-INF/schema/config/scripting.xsd")
    configurationService.subscribeTo(
      filterConfig.getFilterName,
      configurationFile,
      xsdURL,
      this,
      classOf[ScriptingConfig])
  }

  override def destroy(): Unit = {
    configurationService.unsubscribeFrom(configurationFile, this)
  }

  override def doFilter(servletRequest: ServletRequest, servletResponse: ServletResponse, filterChain: FilterChain): Unit = {
    scriptRunner match {
      case None =>
        logger.error("Scripting filter has not received a valid configuration")
        servletResponse.asInstanceOf[HttpServletResponse].sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE)
      case Some(run) =>
        val wrappedRequest = new HttpServletRequestWrapper(servletRequest.asInstanceOf[HttpServletRequest])
        val wrappedResponse = new HttpServletResponseWrapper(servletResponse.asInstanceOf[HttpServletResponse],
          ResponseMode.MUTABLE,
          ResponseMode.MUTABLE)

        val bindings = new SimpleBindings()
        bindings.put("request", wrappedRequest)
        bindings.put("response", wrappedResponse)
        bindings.put("filterChain", filterChain)

        logger.debug("Running script")
        Try(run(bindings)) match {
          case Success(_) =>
            logger.debug("Script Successful")
            wrappedResponse.commitToResponse()
          case Failure(e) =>
            logger.error("Processing failure -- the script threw an Exception", e)
            servletResponse.asInstanceOf[HttpServletResponse].sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR)
        }
    }
  }

  override def isInitialized: Boolean = scriptRunner.isDefined

  override def configurationUpdated(configurationObject: ScriptingConfig): Unit = {
    val language = configurationObject.getLanguage.value()
    val script = configurationObject.getValue
    val manager = new ScriptEngineManager(getClass.getClassLoader)
    val run: Bindings => AnyRef = manager.getEngineByName(language) match {
      case null =>
        throw new UpdateFailedException(s"$language is not a supported language", null)
      case engine: Compilable =>
        val compiled = engine.compile(script)
        bindings => compiled.eval(bindings)
      case engine =>
        bindings => engine.eval(script, bindings)
    }

    // Publish a complete runner so a failed reload leaves the previous script active.
    scriptRunner = Some(run)
  }
}
