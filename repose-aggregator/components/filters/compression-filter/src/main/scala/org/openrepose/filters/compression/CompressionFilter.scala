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

package org.openrepose.filters.compression

import java.io.{EOFException, IOException}
import java.net.URL
import jakarta.inject.{Inject, Named}
import jakarta.servlet._
import jakarta.servlet.http.HttpServletResponse

import com.typesafe.scalalogging.StrictLogging
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.core.filter.FilterConfigHelper
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.external.pjlcompression.CompressingFilter
import org.openrepose.filters.compression.config.ContentCompressionConfig

import scala.jdk.CollectionConverters._
import scala.util.control.NonFatal

@Named
class CompressionFilter @Inject()(configurationService: ConfigurationService, compressingFilterFactory: CompressingFilterFactory)
  extends Filter with UpdateListener[ContentCompressionConfig] with StrictLogging {

  import CompressionFilter._

  private var configurationFile: String = DEFAULT_CONFIG
  private var filterConfig: FilterConfig = _
  @volatile private var actualFilter: CompressingFilter = _

  override def init(filterConfig: FilterConfig): Unit = {
    logger.trace("Compression filter initializing...")
    this.filterConfig = filterConfig
    configurationFile = new FilterConfigHelper(filterConfig).getFilterConfig(DEFAULT_CONFIG)

    logger.info(s"Initializing Compression filter using config $configurationFile")
    val xsdUrl: URL = getClass.getResource(SCHEMA_FILE_NAME)
    configurationService.subscribeTo(filterConfig.getFilterName, configurationFile, xsdUrl, this, classOf[ContentCompressionConfig])

    logger.trace("Compression filter initialized.")
  }

  override def doFilter(request: ServletRequest, response: ServletResponse, filterChain: FilterChain): Unit = {
    val delegate = actualFilter
    val httpResponse = response.asInstanceOf[HttpServletResponse]
    if (delegate == null) {
      logger.error("Filter has not yet initialized... Please check your configuration files and your artifacts directory.")
      httpResponse.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE)
      return
    }

    try {
      delegate.doFilter(request, httpResponse, filterChain)
    } catch {
      case e: IOException if e.getClass == classOf[EOFException] || "Not in GZIP format".equalsIgnoreCase(e.getMessage) =>
        logger.warn("Unable to decompress message. Bad request body or content-encoding")
        logger.debug("Exception: ", e)
        httpResponse.setStatus(HttpServletResponse.SC_BAD_REQUEST)
      case NonFatal(e) =>
        logger.error("Error with the CompressingFilter", e)
        httpResponse.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR)
    }
  }

  override def destroy(): Unit = {
    configurationService.unsubscribeFrom(configurationFile, this.asInstanceOf[UpdateListener[_]])
  }

  override def configurationUpdated(config: ContentCompressionConfig): Unit = {
    val compConfig = config.getCompression

    val actualFilterConfig = new CompressingFilterConfig(filterConfig)
    actualFilterConfig.setInitParameter("statsEnabled", compConfig.isStatsEnabled.toString)
    actualFilterConfig.setInitParameter("javaUtilLogger", logger.underlying.getName)
    actualFilterConfig.setInitParameter("debug", compConfig.isDebug.toString)
    actualFilterConfig.setInitParameter("compressionThreshold", compConfig.getCompressionThreshold.toString)

    def setPatterns(key: String, include: java.util.List[String], exclude: java.util.List[String]): Unit = {
      if (!include.isEmpty) actualFilterConfig.setInitParameter(s"include$key", include.asScala.mkString(","))
      else if (!exclude.isEmpty) actualFilterConfig.setInitParameter(s"exclude$key", exclude.asScala.mkString(","))
    }

    setPatterns("ContentTypes", compConfig.getIncludeContentTypes, compConfig.getExcludeContentTypes)
    setPatterns("UserAgentPatterns", compConfig.getIncludeUserAgentPatterns, compConfig.getExcludeUserAgentPatterns)
    actualFilter = compressingFilterFactory.newCompressingFilter(actualFilterConfig)
  }

  override def isInitialized: Boolean = actualFilter != null
}

object CompressionFilter {
  private final val DEFAULT_CONFIG = "compression.cfg.xml"
  private final val SCHEMA_FILE_NAME = "/META-INF/schema/config/content-compression-configuration.xsd"
}
