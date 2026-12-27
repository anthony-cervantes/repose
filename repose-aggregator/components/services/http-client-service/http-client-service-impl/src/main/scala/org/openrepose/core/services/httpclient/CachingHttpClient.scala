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
package org.openrepose.core.services.httpclient

import java.util.concurrent.ExecutionException

import com.google.common.cache.{Cache, CacheBuilder}
import com.google.common.util.concurrent.{ExecutionError, UncheckedExecutionException}
import com.typesafe.scalalogging.StrictLogging
import org.apache.http._
import org.apache.http.client.methods.CloseableHttpResponse
import org.apache.http.conn.ClientConnectionManager
import org.apache.http.entity.ByteArrayEntity
import org.apache.http.impl.client.CloseableHttpClient
import org.apache.http.params.HttpParams
import org.apache.http.protocol.HttpContext
import org.apache.http.util.EntityUtils

import scala.concurrent.duration.Duration
import scala.util.Try
import scala.util.control.NonFatal

/**
  * Shares in-flight requests by key and caches completed responses for the configured duration.
  * A duration of zero disables caching.
  */
class CachingHttpClient(httpClient: CloseableHttpClient, cacheDuration: Duration)
  extends CloseableHttpClient with StrictLogging {

  private val responses: Cache[String, CloseableHttpResponse] = CacheBuilder.newBuilder()
    .expireAfterWrite(java.time.Duration.ofNanos(cacheDuration.toNanos))
    .build()

  override protected def doExecute(target: HttpHost, request: HttpRequest, context: HttpContext): CloseableHttpResponse = {
    val settings = Option(context).map(CachingHttpClientContext.adapt).getOrElse(CachingHttpClientContext.create())
    val useCache = settings.getUseCache != java.lang.Boolean.FALSE
    val forceRefresh = settings.getForceRefreshCache == java.lang.Boolean.TRUE

    def fetch(): CloseableHttpResponse = makeRepeatable(httpClient.execute(target, request, context))

    Option(settings.getCacheKey) match {
      case Some(key) if (useCache || forceRefresh) && cacheDuration != Duration.Zero =>
        if (forceRefresh) responses.invalidate(key)
        // Cache.get shares a single load with concurrent callers. Failed loads never enter the cache,
        // and the lifetime of a successful response starts only once its body is ready to read.
        try responses.get(key, () => fetch())
        catch {
          case e@(_: ExecutionException | _: UncheckedExecutionException | _: ExecutionError) => throw e.getCause
        }
      case _ =>
        if (settings.getCacheKey == null && (useCache || forceRefresh)) {
          logger.error("Cache key not provided, cache cannot be used for request to {}", target)
        }
        fetch()
    }
  }

  override def close(): Unit = {
    responses.invalidateAll()
    httpClient.close()
  }

  // Delegating methods
  override def getParams: HttpParams = {
    httpClient.getParams
  }

  override def getConnectionManager: ClientConnectionManager = {
    httpClient.getConnectionManager
  }

  private def makeRepeatable(response: CloseableHttpResponse): CloseableHttpResponse = {
    try {
      Option(response.getEntity).filterNot(_.isRepeatable).foreach { entity =>
        val buffered = new ByteArrayEntity(EntityUtils.toByteArray(entity))
        buffered.setContentType(entity.getContentType)
        buffered.setContentEncoding(entity.getContentEncoding)
        response.setEntity(buffered)
      }
      response
    } catch {
      case NonFatal(error) =>
        Try(response.close()).failed.foreach(error.addSuppressed)
        throw error
    }
  }
}
