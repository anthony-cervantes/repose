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
package features.services.atomfeed

import features.filters.keystonev2.AtomFeedResponseSimulator
import org.openrepose.framework.test.ReposeValveTest
import org.openrepose.framework.test.mocks.MockIdentityV2Service
import org.rackspace.deproxy.BodyWriter
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.Endpoint
import org.rackspace.deproxy.Request
import org.rackspace.deproxy.Response

import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern

import static jakarta.servlet.http.HttpServletResponse.SC_OK
import static java.nio.charset.StandardCharsets.UTF_8

abstract class AtomFeedDeliverySpec extends ReposeValveTest {
    AtomFeedResponseSimulator feed

    protected abstract boolean isReverseRead()

    def setup() {
        deproxy = new Deproxy()
        reposeLogSearch.cleanLog()
        feed = new AtomFeedResponseSimulator(properties.atomPort)
        deproxy.addEndpoint(properties.targetPort, 'origin service')
        def identity = new MockIdentityV2Service(properties.identityPort, properties.targetPort)
        deproxy.addEndpoint(properties.identityPort, 'identity service', null, identity.handler)

        Map params = properties.defaultTemplateParams
        repose.configurationProvider.applyConfigs('common', params)
        repose.configurationProvider.applyConfigs('features/filters/keystonev2/common', params)
        repose.configurationProvider.applyConfigs('features/filters/keystonev2/atom', params)
        Map order = reverseRead ? [entryOrder: 'reverse-read', pollingFrequency: 2] : [:]
        repose.configurationProvider.applyConfigs('features/services/atomfeed/unauthenticated', params + order)
    }

    def cleanup() {
        repose?.stop()
        deproxy?.shutdown()
    }

    def "delivers the complete entry to the filter once"() {
        given:
        def entry = feed.atomEntryForTokenInvalidation(id: 'urn:uuid:101')

        when:
        startRepose(feed.handlerWithEntry(entry))

        then:
        receivedIds(1) == [101]
        AtomFeedResponseSimulator.buildXmlToString(entry).readLines().each { line ->
            assert reposeLogSearch.searchByString(Pattern.quote(line.trim())).size() == 1
        }
    }

    def "delivers a batch in the configured order"() {
        when:
        startRepose(batch(201..210))

        then:
        receivedIds(10) == ordered(201..210)
    }

    def "orders consecutive batches independently"() {
        when:
        def endpoint = startRepose(batch(301..325))

        then:
        receivedIds(25) == ordered(301..325)

        when:
        endpoint.defaultHandler = batch(401..425)

        then:
        receivedIds(50) == ordered(301..325) + ordered(401..425)
    }

    def "delivers #scenario in the configured order without replaying old entries"() {
        when:
        startPagedFeed(initial, updated, chunked)

        then:
        receivedIds(newIds.size()) == ordered(newIds)

        where:
        scenario                                    | initial         | updated                         | newIds | chunked
        'an entry on an empty feed'                 | []              | [1..1]                          | 1..1   | false
        'a single entry on a new page'              | [50..26, 25..1] | [51..51, 50..26, 25..1]         | 51..51 | false
        'a single entry on an existing page'        | [49..26, 25..1] | [50..26, 25..1]                 | 50..50 | false
        'multiple entries on a new page'            | [50..26, 25..1] | [55..51, 50..26, 25..1]         | 55..51 | false
        'multiple new pages'                        | [50..26, 25..1] | [85..76, 75..51, 50..26, 25..1] | 85..51 | false
        'entries after the high water mark expires' | [50..26, 25..1] | [80..76, 75..51]                | 80..51 | false
        'entries from a chunked response'           | [50..26, 25..1] | [55..51, 50..26, 25..1]         | 55..51 | true
    }

    private Endpoint startRepose(Closure<Response> updates, Closure<Response> baseline = feed.handler) {
        // The first read sets the high water mark, even if it comes after the Valve is ready.
        def firstRead = new AtomicBoolean(true)
        def endpoint = deproxy.addEndpoint(properties.atomPort, 'atom service', null, { Request request ->
            (firstRead.getAndSet(false) ? baseline : updates).call(request)
        })
        repose.start()
        repose.waitForNon500FromUrl(reposeEndpoint)
        endpoint
    }

    private List<Integer> ordered(List<Integer> ids) {
        reverseRead ? ids.reverse() : ids
    }

    private List<Integer> receivedIds(int count) {
        reposeLogSearch.awaitByString('</atom:entry>', count, 15, TimeUnit.SECONDS)
        reposeLogSearch.searchByString('>.*</atom:id>').collect { line ->
            (line =~ />urn:uuid:(\d+)<\/atom:id>/)[0][1] as int
        }
    }

    private Closure<Response> batch(List<Integer> ids) {
        feed.handlerWithEntries(ids.collect {
            feed.atomEntryForTokenInvalidation(id: "urn:uuid:$it")
        })
    }

    private List<String> renderPages(List<IntRange> pages) {
        feed.pagedTokenInvalidationAtomFeed(pages.collect { ids ->
            ids.collect { [id: "urn:uuid:$it"] }
        })
    }

    private void startPagedFeed(List<IntRange> initial, List<IntRange> updated, boolean chunked) {
        String firstPage = initial ? renderPages(initial).first() : feed.atomFeedWithNoEntries()
        List<String> pages = renderPages(updated)
        Closure<Response> responseFor = { String body ->
            if (!chunked) return new Response(SC_OK, null, feed.headers, body)

            def bytes = new ByteArrayOutputStream()
            BodyWriter.writeBodyChunked(body.getBytes(UTF_8), bytes)
            new Response(SC_OK, null, feed.headers + ['Transfer-Encoding': 'chunked'], bytes.toByteArray())
        }
        startRepose({ Request request ->
            int index = updated.findIndexOf { ids -> request.path.contains("marker=urn:uuid:${ids.first()}") }
            responseFor(pages[Math.max(0, index)])
        }, { Request ignored -> responseFor(firstPage) })
    }
}
