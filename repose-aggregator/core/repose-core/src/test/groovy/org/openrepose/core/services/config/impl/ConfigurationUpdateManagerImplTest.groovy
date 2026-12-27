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

import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.commons.config.parser.common.ConfigurationParser
import org.openrepose.commons.config.resource.ConfigurationResource
import org.openrepose.core.services.event.EventServiceImpl
import org.openrepose.core.services.event.impl.SimpleEvent
import org.openrepose.core.services.threading.impl.ThreadingServiceImpl
import spock.lang.Specification

class ConfigurationUpdateManagerImplTest extends Specification {
    private final events = new EventServiceImpl()
    private final manager = new ConfigurationUpdateManagerImpl(events, new ThreadingServiceImpl())
    private final ConfigurationResource resource = Stub() {
        name() >> 'example.cfg.xml'
    }
    private final ConfigurationParser<String> parser = Stub() {
        read(_) >> 'updated'
    }

    def setup() {
        manager.initialize()
    }

    def cleanup() {
        manager.destroy()
    }

    private void publish() {
        manager.onEvent(new SimpleEvent(ConfigurationEvent.UPDATE, resource, events))
    }

    def "distinct listeners with the same hash subscribe and unsubscribe independently"() {
        given:
        def first = new Listener()
        def second = new Listener()
        manager.registerListener(first, resource, parser, 'one')
        manager.registerListener(second, resource, parser, 'two')

        when:
        publish()
        manager.unregisterListener(first, resource)
        publish()

        then:
        first.values == ['updated']
        second.values == ['updated', 'updated']
    }

    def "ignore a queued update after the last listener unregisters"() {
        given:
        def listener = new Listener()
        manager.registerListener(listener, resource, parser, 'test')
        events.newEvent(ConfigurationEvent.UPDATE, resource)

        when:
        manager.unregisterListener(listener, resource)
        events.nextDispatcher().dispatch()

        then:
        listener.values.empty
    }

    def "registering the same listener twice replaces its parser"() {
        given:
        def listener = new Listener()
        ConfigurationParser<String> replacement = Stub() {
            read(_) >> 'replacement'
        }
        manager.registerListener(listener, resource, parser, 'test')
        manager.registerListener(listener, resource, replacement, 'test')

        when:
        publish()

        then:
        listener.values == ['replacement']
    }

    private static class Listener implements UpdateListener<String> {
        final List<String> values = []

        @Override
        int hashCode() { 42 }

        @Override
        void configurationUpdated(String value) { values.add(value) }

        @Override
        boolean isInitialized() { !values.empty }
    }
}
