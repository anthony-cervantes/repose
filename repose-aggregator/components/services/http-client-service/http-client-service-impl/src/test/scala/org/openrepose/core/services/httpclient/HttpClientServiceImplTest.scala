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

import java.net.URL

import org.apache.http.HttpHost
import org.apache.http.client.methods.RequestBuilder
import org.apache.http.impl.client.CloseableHttpClient
import org.apache.http.protocol.HttpContext
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.{any, eq => isEq, same}
import org.mockito.Mockito.{never, verify, when}
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.services.healthcheck.{HealthCheckService, HealthCheckServiceProxy, Severity}
import org.openrepose.core.services.httpclient.config.{HttpConnectionPoolsConfig, PoolConfig}
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.junit.JUnitRunner
import org.scalatestplus.mockito.MockitoSugar

@RunWith(classOf[JUnitRunner])
class HttpClientServiceImplTest extends AnyFunSpec with MockitoSugar with Matchers {

  private class Fixture {
    val config = mock[ConfigurationService]
    val health = mock[HealthCheckService]
    val proxy = mock[HealthCheckServiceProxy]
    val provider = mock[HttpClientProvider]
    val decommissioner = mock[HttpClientDecommissioner]
    val service = new HttpClientServiceImpl(config, health, provider, decommissioner)

    when(health.register()).thenReturn(proxy)
    service.init()

    val fallback = new InternalHttpClient("default-instance", mock[CloseableHttpClient])
    val other = new InternalHttpClient("other-instance", mock[CloseableHttpClient])

    def pool(id: String, client: InternalHttpClient, isDefault: Boolean = false): PoolConfig = {
      val pool = new PoolConfig()
      pool.setId(id)
      pool.setDefault(isDefault)
      when(provider.createClient(pool)).thenReturn(client)
      pool
    }

    lazy val listener: UpdateListener[HttpConnectionPoolsConfig] = {
      val captured = ArgumentCaptor.forClass(classOf[UpdateListener[HttpConnectionPoolsConfig]])
      verify(config).subscribeTo(isEq(HttpClientServiceImpl.DefaultConfig), any[URL], captured.capture(),
        isEq(classOf[HttpConnectionPoolsConfig]))
      captured.getValue
    }

    def update(pools: PoolConfig*): Unit = {
      val configuration = new HttpConnectionPoolsConfig()
      pools.foreach(configuration.getPool.add)
      listener.configurationUpdated(configuration)
    }

    def configure(): Unit = update(pool("default", fallback, isDefault = true), pool("other", other))

    def verifyDelegates(client: HttpClientServiceClient, expected: InternalHttpClient): Unit = {
      val request = RequestBuilder.get().build()
      client.execute(request)
      verify(expected.getClient).execute(any[HttpHost], same(request), any[HttpContext])
    }
  }

  describe("configuration lifecycle") {
    it("registers an uninitialized configuration listener") {
      new Fixture {
        listener.isInitialized shouldBe false
      }
    }

    it("reports a health issue until the first successful update") {
      new Fixture {
        verify(proxy).reportIssue(any[String], any[String], isEq(Severity.BROKEN))
        configure()
        verify(proxy).resolveIssue(HttpClientServiceImpl.HealthCheckConfigurationIssue)
        listener.isInitialized shouldBe true
      }
    }

    it("unsubscribes the listener and schedules both clients for decommissioning on shutdown") {
      new Fixture {
        configure()
        service.destroy()
        verify(config).unsubscribeFrom(HttpClientServiceImpl.DefaultConfig, listener)
        listener.isInitialized shouldBe false
        an[IllegalStateException] should be thrownBy service.getInternalClient(null)
        verify(decommissioner).decommissionClient(fallback)
        verify(decommissioner).decommissionClient(other)
      }
    }

    it("remains uninitialized after the first update fails and accepts a later valid configuration") {
      new Fixture {
        val broken = new PoolConfig()
        broken.setId("broken")
        broken.setDefault(true)
        when(provider.createClient(broken)).thenThrow(new IllegalArgumentException("bad configuration"))
        an[IllegalArgumentException] should be thrownBy update(broken)
        listener.isInitialized shouldBe false
        verify(proxy, never).resolveIssue(any[String])
        configure()
        service.getInternalClient(null) shouldBe fallback
      }
    }

    it("switches an existing client to the new default after a successful reload") {
      new Fixture {
        configure()
        val client = service.getDefaultClient
        val replacement = new InternalHttpClient("new-instance", mock[CloseableHttpClient])
        update(pool("new", replacement, isDefault = true))
        verifyDelegates(client, replacement)
        verify(decommissioner).decommissionClient(fallback)
        verify(decommissioner).decommissionClient(other)
        verify(decommissioner, never).decommissionClient(replacement)
      }
    }

    it("keeps the working default and releases partial replacements when a later pool fails") {
      new Fixture {
        configure()
        val replacement = new InternalHttpClient("new-instance", mock[CloseableHttpClient])
        val broken = new PoolConfig()
        broken.setId("broken")
        when(provider.createClient(broken)).thenThrow(new IllegalArgumentException("bad configuration"))
        an[IllegalArgumentException] should be thrownBy update(pool("new", replacement, isDefault = true), broken)
        service.getInternalClient(null) shouldBe fallback
        service.getInternalClient("other") shouldBe other
        verify(decommissioner).decommissionClient(replacement)
        verify(decommissioner, never).decommissionClient(fallback)
        verify(decommissioner, never).decommissionClient(other)
      }
    }
  }

  describe("client selection") {
    it("rejects requests before the initial configuration arrives") {
      new Fixture {
        an[IllegalStateException] should be thrownBy service.getInternalClient(null)
      }
    }

    it("uses the default pool for getDefaultClient") {
      new Fixture {
        configure()
        verifyDelegates(service.getDefaultClient, fallback)
      }
    }

    Seq(null, "missing", "other").foreach { id =>
      it(s"routes getClient($id) to the appropriate pool") {
        new Fixture {
          configure()
          verifyDelegates(service.getClient(id), if (id == "other") other else fallback)
        }
      }

      it(s"selects the correct internal client for $id") {
        new Fixture {
          configure()
          service.getInternalClient(id) shouldBe (if (id == "other") other else fallback)
        }
      }
    }
  }
}
