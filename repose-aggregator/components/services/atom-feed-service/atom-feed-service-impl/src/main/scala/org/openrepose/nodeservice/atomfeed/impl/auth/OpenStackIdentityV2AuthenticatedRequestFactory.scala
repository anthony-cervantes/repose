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
package org.openrepose.nodeservice.atomfeed.impl.auth

import java.io.IOException
import java.util

import jakarta.servlet.http.HttpServletResponse.SC_OK
import jakarta.ws.rs.core.{HttpHeaders, MediaType}
import org.apache.http.client.entity.EntityBuilder
import org.apache.http.client.methods.RequestBuilder
import org.apache.http.entity.ContentType
import org.openrepose.commons.utils.http.CommonHttpHeader
import org.openrepose.commons.utils.logging.TracingHeaderHelper
import org.openrepose.core.services.httpclient.{CachingHttpClientContext, HttpClientService}
import org.openrepose.docs.repose.atom_feed_service.v1.{AtomFeedConfigType, OpenStackIdentityV2AuthenticationType}
import org.openrepose.nodeservice.atomfeed.{AuthenticatedRequestFactory, AuthenticationRequestContext, AuthenticationRequestException, FeedReadRequest}
import play.api.libs.json.Json

import scala.util.Using
import scala.util.control.NonFatal

/** Fetches a token for this feed's configured identity and reuses it until invalidated. */
class OpenStackIdentityV2AuthenticatedRequestFactory(feedConfig: AtomFeedConfigType,
                                                    authConfig: OpenStackIdentityV2AuthenticationType,
                                                    httpClientService: HttpClientService)
  extends AuthenticatedRequestFactory {

  private val httpClient = httpClientService.getClient(feedConfig.getConnectionPoolId)
  @volatile private var cachedToken = Option.empty[String]

  override def authenticateRequest(request: FeedReadRequest, context: AuthenticationRequestContext): FeedReadRequest = {
    val token = cachedToken.getOrElse {
      val fresh = try getToken(context) catch {
        case NonFatal(error) => throw new AuthenticationRequestException("Failed to authenticate the request.", error)
      }
      cachedToken = Some(fresh)
      fresh
    }
    request.getHeaders.put(CommonHttpHeader.AUTH_TOKEN, util.Arrays.asList(token))
    request
  }

  private def getToken(context: AuthenticationRequestContext): String = {
    val trace = TracingHeaderHelper.createTracingHeader(context.getRequestId,
      s"1.1 Repose (Repose/${context.getReposeVersion})", authConfig.getUsername)
    val credentials = Json.obj("username" -> authConfig.getUsername, "password" -> authConfig.getPassword)
    val payload = Json.obj("auth" -> Json.obj("passwordCredentials" -> credentials))
    val request = RequestBuilder.post(s"${authConfig.getUri}/v2.0/tokens")
      .setHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON)
      .setHeader(CommonHttpHeader.TRACE_GUID, trace)
      .setEntity(EntityBuilder.create().setText(Json.stringify(payload)).setContentType(ContentType.APPLICATION_JSON).build())
      .build()

    // The token belongs to this feed. Sharing a cached POST across feeds can also resurrect invalidated tokens.
    val contextWithoutCache = CachingHttpClientContext.create().setUseCache(false)
    Using.resource(httpClient.execute(request, contextWithoutCache)) { response =>
      val status = response.getStatusLine.getStatusCode
      if (status != SC_OK) throw new IOException(s"Failed to retrieve token from identity service, status code: $status")
      (Json.parse(response.getEntity.getContent) \ "access" \ "token" \ "id").as[String]
    }
  }

  override def onInvalidCredentials(): Unit = cachedToken = None
}
