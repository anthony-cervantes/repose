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

import java.io.IOException

import org.apache.http.client.methods.{CloseableHttpResponse, RequestBuilder}
import org.apache.http.client.{ClientProtocolException, ResponseHandler}
import org.apache.http.impl.client.CloseableHttpClient
import org.apache.http.protocol.HttpContext
import org.apache.http.{HttpHost, HttpRequest}
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.{any, eq => isEq, same}
import org.mockito.Mockito.{verify, when}
import org.mockito.Mockito
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar

@RunWith(classOf[JUnitRunner])
class HttpClientServiceClientTest extends AnyFunSpec with MockitoSugar with Matchers {

  private class Fixture {
    val service = mock[InternalHttpClientService]
    val users = mock[HttpClientUserManager]
    val delegate = mock[CloseableHttpClient]
    val wrapped = new InternalHttpClient("instance", delegate)
    val client = new HttpClientServiceClient(service, users, "pool")
    val target = HttpHost.create("localhost")
    val request = RequestBuilder.get("http://localhost/").build()
    val context = CachingHttpClientContext.create()
    val handler: ResponseHandler[CloseableHttpResponse] = _.asInstanceOf[CloseableHttpResponse]

    when(service.getInternalClient("pool")).thenReturn(wrapped)

    def execution = when(delegate.execute(any[HttpHost], any[HttpRequest], any[HttpContext]))

    def verifyUsage(): Unit = {
      val user = ArgumentCaptor.forClass(classOf[String])
      val order = Mockito.inOrder(service, users, delegate)
      order.verify(service).getInternalClient("pool")
      order.verify(users).registerUser(isEq(wrapped.getInstanceId), user.capture())
      order.verify(delegate).execute(any[HttpHost], same(request), any[HttpContext])
      order.verify(users).deregisterUser(wrapped.getInstanceId, user.getValue)
      user.getValue should not be empty
    }
  }

  private val overloads = Seq[(String, Fixture => CloseableHttpResponse)](
    ("request", f => f.client.execute(f.request)),
    ("request, context", f => f.client.execute(f.request, f.context)),
    ("target, request", f => f.client.execute(f.target, f.request)),
    ("target, request, context", f => f.client.execute(f.target, f.request, f.context)),
    ("request, handler", f => f.client.execute(f.request, f.handler)),
    ("request, handler, context", f => f.client.execute(f.request, f.handler, f.context)),
    ("target, request, handler", f => f.client.execute(f.target, f.request, f.handler)),
    ("target, request, handler, context", f => f.client.execute(f.target, f.request, f.handler, f.context))
  )

  overloads.foreach { case (arguments, execute) =>
    describe(s"execute($arguments)") {
      it("returns the delegated response and releases the registered user") {
        val f = new Fixture
        val response = mock[CloseableHttpResponse]
        f.execution.thenReturn(response)
        execute(f) shouldBe response
        f.verifyUsage()
      }

      Seq(new IOException(), new ClientProtocolException(), new RuntimeException()).foreach { failure =>
        it(s"releases the registered user and propagates ${failure.getClass.getSimpleName}") {
          val f = new Fixture
          f.execution.thenThrow(failure)
          intercept[Exception](execute(f)) shouldBe failure
          f.verifyUsage()
        }
      }
    }
  }

  it("delegates getParams to the current client") {
    val f = new Fixture
    f.client.getParams
    verify(f.service).getInternalClient("pool")
    verify(f.delegate).getParams
  }

  it("delegates getConnectionManager to the current client") {
    val f = new Fixture
    f.client.getConnectionManager
    verify(f.service).getInternalClient("pool")
    verify(f.delegate).getConnectionManager
  }
}
