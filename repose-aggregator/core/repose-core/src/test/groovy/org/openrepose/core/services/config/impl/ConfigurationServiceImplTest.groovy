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
package org.openrepose.core.services.config.impl

import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentCaptor
import org.openrepose.commons.config.manager.ConfigurationUpdateManager
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.commons.config.parser.common.ConfigurationParser
import org.openrepose.commons.config.resource.ConfigurationResourceResolver
import org.openrepose.commons.config.resource.impl.BufferedURLConfigurationResource
import org.openrepose.commons.config.resource.impl.ByteArrayConfigurationResource
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.systemmodel.config.SystemModel

import static org.mockito.ArgumentMatchers.any
import static org.mockito.Mockito.*

class ConfigurationServiceImplTest {
    private ConfigurationService configurationService
    private ConfigurationUpdateManager configurationUpdateManager
    private ConfigurationResourceResolver configurationResourceResolver

    @Rule
    public final TemporaryFolder configs = new TemporaryFolder()

    @Before
    void setup() {
        configurationUpdateManager = mock(ConfigurationUpdateManager)
        configurationResourceResolver = mock(ConfigurationResourceResolver)

        configurationService = new ConfigurationServiceImpl(configurationUpdateManager, 'config')
        configurationService.init()
        configurationService.setResourceResolver(configurationResourceResolver)
    }

    @Test
    void "an edit during initial notification remains visible to the configuration watcher"() {
        File file = configs.newFile('test.cfg')
        file.text = 'initial'
        def resource = new BufferedURLConfigurationResource(file.toURI().toURL())
        when(configurationResourceResolver.resolve(file.name)).thenReturn(resource)
        def parser = [read: { it.newInputStream().text }] as ConfigurationParser
        def received = []
        def listener = [configurationUpdated: { value ->
            received << value
            file.text = 'revised'
        }] as UpdateListener

        configurationService.subscribeTo('test-filter', file.name, listener, parser, true)

        assert received == ['initial']
        verify(configurationUpdateManager).registerListener(listener, resource, parser, 'test-filter')
        assert resource.updated()
        assert parser.read(resource) == 'revised'
        assert !resource.updated()
    }

    @Test
    void "a missing file is watched until it appears"() {
        File file = new File(configs.root, 'late.cfg')
        def resource = new BufferedURLConfigurationResource(file.toURI().toURL())
        when(configurationResourceResolver.resolve(file.name)).thenReturn(resource)
        def parser = mock(ConfigurationParser)
        def listener = mock(UpdateListener)

        configurationService.subscribeTo('test-filter', file.name, listener, parser, true)

        verifyNoInteractions(parser, listener)
        verify(configurationUpdateManager).registerListener(listener, resource, parser, 'test-filter')
        file.text = 'created'
        assert resource.updated()
    }

    @Test
    void "reuse parsers only for the same configuration class and schema"() {
        def xml = '''<system-model xmlns="http://docs.openrepose.org/repose/system-model/v2.0">
            <nodes><node id="test" hostname="localhost" http-port="8080"/></nodes>
            <destinations><endpoint id="target" protocol="http" port="8081" default="true"/></destinations>
        </system-model>'''
        def resource = new ByteArrayConfigurationResource('system-model.cfg.xml', xml.getBytes('UTF-8'))
        when(configurationResourceResolver.resolve(resource.name())).thenReturn(resource)
        def listener = mock(UpdateListener)
        def schema = getClass().getResource('/META-INF/schema/system-model/system-model.xsd')

        configurationService.subscribeTo(resource.name(), schema, listener, SystemModel)
        configurationService.subscribeTo(resource.name(), schema, listener, SystemModel)
        configurationService.subscribeTo(resource.name(), listener, SystemModel)

        def parsers = ArgumentCaptor.forClass(ConfigurationParser)
        verify(configurationUpdateManager, times(3)).registerListener(eq(listener), eq(resource), parsers.capture(), eq(''))
        verify(listener, times(3)).configurationUpdated(any(SystemModel))
        assert parsers.allValues[0].is(parsers.allValues[1])
        assert !parsers.allValues[0].is(parsers.allValues[2])
    }
}
