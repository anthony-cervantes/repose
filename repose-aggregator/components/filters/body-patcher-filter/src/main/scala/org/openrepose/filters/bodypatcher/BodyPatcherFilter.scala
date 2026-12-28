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
package org.openrepose.filters.bodypatcher

import java.io.{ByteArrayInputStream, InputStream}
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import jakarta.inject.{Inject, Named}
import jakarta.servlet._
import jakarta.servlet.http.HttpServletResponse.SC_BAD_REQUEST
import jakarta.servlet.http.{HttpServletRequest, HttpServletResponse}

import com.fasterxml.jackson.core.JsonParseException
import cats.instances.try_._
import diffson.jsonpatch.JsonPatch
import diffson.playJson._
import diffson.playJson.DiffsonProtocol._
import org.openrepose.commons.utils.io.stream.ServletInputStreamWrapper
import org.openrepose.commons.utils.servlet.http.ResponseMode.{MUTABLE, PASSTHROUGH}
import org.openrepose.commons.utils.servlet.http.{HttpServletRequestWrapper, HttpServletResponseWrapper}
import org.openrepose.commons.utils.string.RegexStringOperators
import org.openrepose.core.filter.AbstractConfiguredFilter
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.filters.bodypatcher.config.{BodyPatcherConfig, ChangeDetails, Patch}
import play.api.libs.json.{JsValue, Json => PJson}

import scala.jdk.CollectionConverters._
import scala.util.matching.Regex
import scala.util.Try

@Named
class BodyPatcherFilter @Inject()(configurationService: ConfigurationService)
  extends AbstractConfiguredFilter[BodyPatcherConfig](configurationService) with RegexStringOperators {
  import BodyPatcherFilter._

  override val DEFAULT_CONFIG: String = "body-patcher.cfg.xml"
  override val SCHEMA_LOCATION: String = "/META-INF/schema/config/body-patcher.xsd"

  override def doWork(httpRequest: HttpServletRequest, httpResponse: HttpServletResponse, chain: FilterChain): Unit = {
    val changes = filterPathChanges(httpRequest)
    val requestPatches = filterJsonPatches(filterRequestChanges(changes))
    val responsePatches = filterJsonPatches(filterResponseChanges(changes))

    val request = if (requestPatches.nonEmpty && determineContentType(httpRequest.getContentType) == Json) {
      try {
        logger.debug("Applying json patches on the request")
        val body = patchBody(httpRequest.getInputStream, requestPatches)
        new HttpServletRequestWrapper(httpRequest, new ServletInputStreamWrapper(body))
      } catch {
        case _: BodyUnparseableException =>
          httpResponse.sendError(SC_BAD_REQUEST, "Body was unparseable as specified content type")
          return
      }
    } else {
      httpRequest
    }

    if (responsePatches.isEmpty) {
      chain.doFilter(request, httpResponse)
    } else {
      val response = new HttpServletResponseWrapper(httpResponse, PASSTHROUGH, MUTABLE)
      chain.doFilter(request, response)
      response.uncommit()

      if (determineContentType(response.getContentType) == Json) {
        logger.debug("Applying json patches on the response")
        response.setOutput(patchBody(response.getOutputStreamAsInputStream, responsePatches))
      }
      response.commitToResponse()
    }
  }

  private def patchBody(input: InputStream, patches: List[String]): ByteArrayInputStream = {
    val body = try {
      PJson.parse(input)
    } catch {
      case error: JsonParseException =>
        logger.debug("Bad Json body", error)
        throw BodyUnparseableException("Couldn't parse the body as json", error)
    }
    new ByteArrayInputStream(PJson.toBytes(applyJsonPatches(body, patches)))
  }

  def filterPathChanges(request: HttpServletRequest): List[ChangeDetails] = {
    val path = URLDecoder.decode(request.getRequestURI, StandardCharsets.UTF_8)
    configuration.getChange.asScala.iterator.filter(_.getPath =~ path).toList
  }

  def filterRequestChanges(changes: List[ChangeDetails]): List[Patch] = {
    changes.flatMap(change => Option(change.getRequest))
  }

  def filterResponseChanges(changes: List[ChangeDetails]): List[Patch] = {
    changes.flatMap(change => Option(change.getResponse))
  }

  def determineContentType(contentType: String): ContentType = {
    Option(contentType).getOrElse("").toLowerCase(Locale.ROOT) match {
      case Json.regex() => Json
      case Xml.regex() => Xml
      case _ => Other
    }
  }

  def filterJsonPatches(patches: List[Patch]): List[String] = {
    patches.flatMap(patch => Option(patch.getJson))
  }

  def applyJsonPatches(body: JsValue, patches: List[String]): JsValue = {
    patches.foldLeft(body)((content: JsValue, patch: String) => {
      val jsPatch = PJson.parse(patch).as[JsonPatch[JsValue]]
      jsPatch[Try](content).get
    })
  }
}

object BodyPatcherFilter {
  case class BodyUnparseableException(message: String, cause: Throwable) extends Exception(message, cause)

  sealed trait ContentType { val regex: Regex }
  case object Json extends ContentType { override val regex: Regex = ".*json.*".r }
  case object Xml extends ContentType { override val regex: Regex = ".*xml.*".r }
  case object Other extends ContentType { override val regex: Regex = ".*".r }
}
