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
package org.openrepose.nodeservice

import io.opentracing.Tracer
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.core.services.RequestProxyService
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.services.datastore.DatastoreService
import org.openrepose.core.services.datastore.distributed.config.DistributedDatastoreConfiguration
import org.openrepose.core.services.healthcheck.HealthCheckService
import org.openrepose.core.services.healthcheck.HealthCheckServiceProxy
import org.openrepose.core.services.uriredaction.UriRedactionService
import org.openrepose.core.systemmodel.config.Service
import org.openrepose.core.systemmodel.config.ServicesList
import org.openrepose.core.systemmodel.config.SystemModel
import org.openrepose.nodeservice.distributed.jetty.DistributedDatastoreLauncherService
import org.openrepose.nodeservice.distributed.jetty.DistributedDatastoreServer
import org.openrepose.nodeservice.distributed.servlet.DistributedDatastoreServlet
import org.openrepose.nodeservice.remote.RemoteDatastoreLauncherService

import static org.junit.Assert.assertThrows
import static org.mockito.Mockito.*

class DatastoreLauncherServiceTest {
    private final ConfigurationService config = mock(ConfigurationService)
    private final DatastoreService store = mock(DatastoreService)
    private final HealthCheckService health = mock(HealthCheckService)
    private final HealthCheckServiceProxy owner = mock(HealthCheckServiceProxy)
    private final RequestProxyService proxy = mock(RequestProxyService)

    @Before
    void registerHealthOwner() {
        when(health.register()).thenReturn(owner)
    }

    @Test
    void "remote datastore subscribes only once and releases its reports before deregistering"() {
        def launcher = new RemoteDatastoreLauncherService('node', store, config, health, proxy)
        launcher.init()
        checkLifecycle(launcher, 'remote-datastore', RemoteDatastoreLauncherService.DEFAULT_CONFIG_NAME)
        verify(config).subscribeTo(eq('remote-datastore.cfg.xml'), any(URL) as URL, any(UpdateListener), any(Class))
        verify(store).destroyDatastore('remote-datastore')
    }

    @Test
    void "distributed datastore releases its reports before deregistering"() {
        def launcher = new DistributedDatastoreLauncherService('node', '.', 'test', store, config, proxy,
            mock(UriRedactionService), mock(Tracer), health)
        launcher.initialize()
        checkLifecycle(launcher, 'dist-datastore', 'dist-datastore.cfg.xml')
        verify(config).subscribeTo(eq(''), eq('dist-datastore.cfg.xml'), any(URL), any(UpdateListener), any(Class))
    }

    @Test
    void "a failed bind stays failed until the port is available and can be retried"() {
        def server = new DistributedDatastoreServer('node', mock(DistributedDatastoreServlet), new DistributedDatastoreConfiguration())
        def occupied = new ServerSocket(0)
        int port = occupied.localPort
        try {
            2.times {
                assertThrows(IOException) { server.runServer(port, '.') }
                assert server.port == 0
            }

            occupied.close()
            server.runServer(port, '.')
            assert server.port == port
            new Socket(InetAddress.loopbackAddress, port).close()

            server.stop()
            assert server.port == 0
            server.runServer(port, '.')
            new Socket(InetAddress.loopbackAddress, port).close()
        } finally {
            occupied.close()
            server.stop()
        }
    }

    private void checkLifecycle(launcher, String service, String filename) {
        def listener = ArgumentCaptor.forClass(UpdateListener)
        verify(config).subscribeTo(eq('system-model.cfg.xml'), any(URL) as URL, listener.capture(), eq(SystemModel))
        def model = new SystemModel(services: new ServicesList())
        model.services.service.add(new Service(name: service))
        listener.value.configurationUpdated(model)
        listener.value.configurationUpdated(model)

        launcher.destroy()
        verify(config).unsubscribeFrom(eq(filename), any(UpdateListener))
        def order = inOrder(owner)
        order.verify(owner).resolveIssue(anyString())
        order.verify(owner).deregister()
    }
}
