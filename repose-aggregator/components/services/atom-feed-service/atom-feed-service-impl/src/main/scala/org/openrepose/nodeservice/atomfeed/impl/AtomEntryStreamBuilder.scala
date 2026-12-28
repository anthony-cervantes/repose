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
package org.openrepose.nodeservice.atomfeed.impl

import java.io.InputStream
import java.net.URI
import java.util

import org.apache.abdera.Abdera
import org.apache.abdera.model.{Entry, Feed}
import org.apache.abdera.parser.stax.util.FOMList
import org.apache.http.client.{HttpClient, ResponseHandler}
import org.apache.http.client.methods.RequestBuilder
import org.openrepose.commons.utils.http.CommonHttpHeader
import org.openrepose.commons.utils.logging.TracingHeaderHelper
import org.openrepose.core.services.httpclient.CachingHttpClientContext
import org.openrepose.nodeservice.atomfeed.{AuthenticatedRequestFactory, AuthenticationRequestContext, FeedReadRequest}

import scala.jdk.CollectionConverters._
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._
import scala.concurrent.{Await, Future}

object AtomEntryStreamBuilder {

  private val parser = Abdera.getInstance().getParser

  private case class Page(entries: LazyList[Entry], next: Option[URI])

  // Materialize this page while the response is open. The client closes it before
  // the next page or an authentication retry needs a connection from the same pool.
  private val parsePage: ResponseHandler[Either[Int, Page]] = response => {
    val status = response.getStatusLine.getStatusCode
    if (status < 200 || status >= 300) Left(status)
    else {
      val content = Option(response.getEntity).map(_.getContent).getOrElse(InputStream.nullInputStream())
      val feed = parser.parse[Feed](content).getRoot
      val entries = feed.getEntries.asInstanceOf[FOMList[Entry]].getAsList.asScala.to(LazyList)
      val next = feed.getLinks.asScala.find(_.getRel == "next").map(_.getResolvedHref.toURI)
      Right(Page(entries, next))
    }
  }

  /** Read the first page immediately and follow further pages as their entries are consumed. */
  def build(baseFeedURI: URI,
            httpClient: HttpClient,
            context: AuthenticationRequestContext,
            authenticator: Option[AuthenticatedRequestFactory] = None,
            authenticationTimeout: Duration = 1.second): LazyList[Entry] = {
    def read(uri: URI, retry: Boolean = true): LazyList[Entry] = {
      val request = new FeedReadRequest(uri)
      val authenticated = authenticator match {
        case Some(factory) =>
          val result = Future(factory.authenticateRequest(request, context))
          Option(Await.result(result, authenticationTimeout)).getOrElse {
            throw AuthenticationException("The authenticator returned no Atom request.")
          }
        case None => request
      }
      val trace = TracingHeaderHelper.createTracingHeader(context.getRequestId,
        s"1.1 Repose (Repose/${context.getReposeVersion})", None)
      authenticated.getHeaders.put(CommonHttpHeader.TRACE_GUID, util.Arrays.asList(trace))
      val get = RequestBuilder.get(authenticated.getURI)
      authenticated.getHeaders.asScala.foreach { case (name, values) =>
        values.asScala.foreach(value => get.addHeader(name, value))
      }

      // Each poll must observe the current feed, including retries and subsequent pages.
      val uncached = CachingHttpClientContext.create().setUseCache(false)
      httpClient.execute(get.build(), parsePage, uncached) match {
        case Right(Page(entries, Some(next))) if entries.isEmpty => read(next)
        case Right(Page(entries, Some(next))) => entries #::: read(next)
        case Right(Page(entries, None)) => entries
        case Left(status) if status >= 400 && status < 500 =>
          authenticator.foreach(_.onInvalidCredentials())
          if (retry) read(uri, retry = false)
          else throw ClientErrorException(s"Could not handle Atom service response code: $status")
        case Left(status) => throw ServerResponseException(s"Could not handle Atom service response code: $status")
      }
    }

    read(baseFeedURI)
  }

  case class ServerResponseException(message: String) extends Exception(message)

  case class ClientErrorException(message: String) extends Exception(message)

  case class AuthenticationException(message: String) extends Exception(message)

}
