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
package org.openrepose.framework.test

import spock.lang.Specification
import spock.lang.TempDir

class ReposeConfigurationProviderTest extends Specification {
    @TempDir File root

    def "overlay nested templates, preserving unknown placeholders and key material"() {
        given:
        def provider = new ReposeConfigurationProvider(new File(root, 'live').path, root.path)
        def source = new File(root, 'source/nested')
        source.mkdirs()
        new File(source, 'config.xml').text = '<test port="${port}" name="${missing}">é</test>'
        def bytes = [0, -128, -1, *'${port}'.bytes] as byte[]
        def keys = ['a.jks', 'b.p12', 'c.pfx', 'd.pem']
        keys.each { new File(source, it).bytes = bytes }
        def target = new File(root, 'live/nested')
        provider.applyConfigs('source', [port: 10])

        when:
        provider.applyConfigs('source', [port: 20])

        then:
        new File(target, 'config.xml').text == '<test port="20" name="${missing}">é</test>'
        keys.every { Arrays.equals(new File(target, it).bytes, bytes) }

        when:
        provider.cleanConfigDirectory()

        then:
        provider.reposeConfigDir.list().length == 0
        source.list().length == 5
    }

    def "missing configuration sources are reported"() {
        when:
        new ReposeConfigurationProvider(root.path, root.path).applyConfigs('absent')

        then:
        thrown(IllegalArgumentException)
    }
}
