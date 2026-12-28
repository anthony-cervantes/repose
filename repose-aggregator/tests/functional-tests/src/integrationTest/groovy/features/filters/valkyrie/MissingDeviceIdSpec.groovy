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
package features.filters.valkyrie

import groovy.json.JsonSlurper
import spock.lang.Shared

abstract class MissingDeviceIdSpec extends ValkyrieCollectionSpec {
    @Shared private String action

    protected void startWithAction(String configuredAction, String... overlays) {
        action = configuredAction
        startValkyrie('valkyrie', 'valkyrie/collectionresources', *overlays)
    }

    def "handle missing device IDs with access to #first and #second"() {
        when:
        def chain = requestResources('GET', first, second, WITH_INVALID_IDS)

        then:
        chain.handlings.size() == 1
        if (action == 'fail') {
            assert chain.receivedResponse.code == '500'
        } else {
            assert chain.receivedResponse.code == '200'
            def result = new JsonSlurper().parseText(chain.receivedResponse.body as String)
            int expected = matching + (action == 'keep' ? 3 : 0)
            assert result.values.size() == expected
            assert result.metadata.count == expected
        }

        where:
        first    | second   | matching
        '520707' | '511123' | 1
        '520708' | '511123' | 1
        '520707' | '520708' | 2
        '520705' | '520706' | 0
    }
}
