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

import java.util.concurrent.{ExecutionException, Future, FutureTask}

import com.google.common.cache.{Cache, CacheBuilder}
import com.typesafe.scalalogging.StrictLogging
import org.apache.http._
import org.apache.http.client.methods.CloseableHttpResponse
import org.apache.http.conn.ClientConnectionManager
import org.apache.http.entity.ByteArrayEntity
import org.apache.http.impl.client.CloseableHttpClient
import org.apache.http.params.HttpParams
import org.apache.http.protocol.HttpContext
import org.apache.http.util.EntityUtils

import scala.collection.mutable
import scala.concurrent.duration.Duration
import scala.util.Try
import scala.util.control.NonFatal

/**
  * Shares in-flight requests by key and caches completed responses for the configured duration.
  * A forced refresh takes precedence over an older load. A duration of zero disables caching.
  */
class CachingHttpClient(httpClient: CloseableHttpClient, cacheDuration: Duration)
  extends CloseableHttpClient with StrictLogging {

  private val pending = mutable.Map.empty[String, FutureTask[CloseableHttpResponse]]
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
        cached(key, forceRefresh)(fetch())
      case _ =>
        if (settings.getCacheKey == null && (useCache || forceRefresh)) {
          logger.error("Cache key not provided, cache cannot be used for request to {}", target)
        }
        fetch()
    }
  }

  private def cached(key: String, refresh: Boolean)(fetch: => CloseableHttpResponse): CloseableHttpResponse = {
    // Only the handoff between pending and completed responses needs the lock. Never hold it during I/O.
    val (task, owner) = pending.synchronized {
      if (refresh) {
        pending.remove(key)
        responses.invalidate(key)
      }
      val cachedResponse = responses.getIfPresent(key)
      if (cachedResponse != null) return cachedResponse

      pending.get(key) match {
        case Some(active) => (active, false)
        case None =>
          val next = new FutureTask[CloseableHttpResponse](() => fetch)
          pending.update(key, next)
          (next, true)
      }
    }

    if (owner) {
      task.run()
      pending.synchronized {
        // A forced refresh can supersede this request while it is still running.
        if (pending.get(key).contains(task)) {
          pending.remove(key)
          if (task.state() == Future.State.SUCCESS) responses.put(key, task.resultNow())
        }
      }
    }
    try task.get()
    catch { case e: ExecutionException => throw e.getCause }
  }

  override def close(): Unit = {
    pending.synchronized {
      pending.clear()
      responses.invalidateAll()
    }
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
