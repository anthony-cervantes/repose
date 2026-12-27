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
package features.filters.ratelimiting

import groovy.json.JsonSlurper
import groovy.xml.XmlSlurper
import org.openrepose.framework.test.ReposeValveTest
import org.rackspace.deproxy.Deproxy
import org.rackspace.deproxy.MessageChain
import org.rackspace.deproxy.Response
import spock.lang.Tag

import static jakarta.servlet.http.HttpServletResponse.*

@Tag("scaffold.category.Filters")
class AbsoluteRateLimitTest extends ReposeValveTest {
    final def xmlAbsoluteLimitResponse = {
        return new Response(SC_OK,
                "OK", ["Content-Type": "application/xml"],
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                        "<limits xmlns=\"http://docs.openstack.org/common/api/v1.0\"><absolute>" +
                        "<limit name=\"Admin\" value=\"15\"/><limit name=\"Tech\" value=\"10\"/>" +
                        "<limit name=\"Demo\" value=\"5\"/></absolute></limits>")
    }

    final def jsonAbsoluteLimitResponse = {
        return new Response(SC_OK,
                "OK", ["Content-Type": "application/json"],
                """{
    "limits": {
        "rate": [],
        "absolute": {
            "maxServerMeta": 40,
            "maxPersonality": 5,
            "totalPrivateNetworksUsed": 0,
            "maxImageMeta": 40,
            "maxPersonalitySize": 1000,
            "maxSecurityGroupRules": -1,
            "maxTotalKeypairs": 100,
            "totalCoresUsed": 0,
            "totalRAMUsed": 0,
            "totalInstancesUsed": 0,
            "maxSecurityGroups": -1,
            "totalFloatingIpsUsed": 0,
            "maxTotalCores": -1,
            "totalSecurityGroupsUsed": 0,
            "maxTotalPrivateNetworks": 3,
            "maxTotalFloatingIps": -1,
            "maxTotalInstances": 100,
            "maxTotalRAMSize": 131072
        }
    }
}""")
    }

    final def watResponse = {
        return new Response(SC_OK, "OK", ["Content-Type": "application/wat"], "LOL")
    }

    def setupSpec() {
        deproxy = new Deproxy()
        deproxy.addEndpoint(properties.targetPort)

        def params = properties.getDefaultTemplateParams()
        repose.configurationProvider.applyConfigs("common", params)
        repose.configurationProvider.applyConfigs("features/filters/ratelimiting/onenodes", params)
        repose.start()
        repose.waitForNon500FromUrl(reposeEndpoint)
    }

    def "combine #upstream absolute limits for #group with Accept #accept"() {
        given:
        def headers = ['X-PP-Groups': "${group};q=1.0".toString(),
                       'X-PP-User': group == 'unlimited' ? 'unlimited-user' : 'user']
        if (accept) headers.Accept = accept
        def expectedFormat = accept == 'application/xml' ? 'application/xml' : 'application/json'
        def expected = upstream == 'xml' ? [Admin: 15, Tech: 10, Demo: 5] :
            [maxServerMeta: 40, totalPrivateNetworksUsed: 0, maxSecurityGroups: -1]

        when:
        def response = deproxy.makeRequest(
            url: reposeEndpoint + '/service2/limits',
            headers: headers,
            defaultHandler: upstream == 'xml' ? xmlAbsoluteLimitResponse : jsonAbsoluteLimitResponse
        ).receivedResponse

        then:
        response.code as Integer == SC_OK
        response.headers.findAll('Content-Type').contains(expectedFormat)
        def body = response.body as String
        def limits = parseLimits(body, expectedFormat)
        (limits.rate.size() == 0) == (group == 'unlimited')
        limits.absolute.subMap(expected.keySet()) == expected
        if (group == 'unique' && expectedFormat == 'application/json') {
            assert body.contains("service/\\\\w*")
            assert body.contains("service/\\\\s*")
            assert body.contains("service/(\\\".+\\")
            assert body.contains("service/\\\\d*")
        }

        where:
        [group, upstream, accept] << [
            ['unlimited', 'customer', 'unique'],
            ['xml', 'json'],
            ['application/xml', 'application/json', null, '*/*']
        ].combinations()
    }

    private static Map parseLimits(String body, String format) {
        if (format == 'application/json') {
            return new JsonSlurper().parseText(body).limits
        }
        def limits = new XmlSlurper().parseText(body)
        def absolute = limits.absolute.limit.collectEntries {
            [(it.@name.text()): it.@value.text().toInteger()]
        }
        [rate: limits.rates.rate, absolute: absolute]
    }

    def "unsupported upstream media type gives a 502 with Accept #accept"() {
        given:
        def headers = ['X-PP-Groups': 'unlimited;q=1.0', 'X-PP-User': 'unlimited-user']
        if (accept) headers.Accept = accept

        when:
        def response = deproxy.makeRequest(url: reposeEndpoint + '/service2/limits',
            headers: headers, defaultHandler: watResponse).receivedResponse

        then:
        response.code as Integer == SC_BAD_GATEWAY
        response.body as ArrayList<Integer> == [76, 79, 76] // LOL

        where:
        accept << ['application/xml', 'application/json', null, '*/*']
    }

    def "invalid Accept header returns 406 without reaching the origin"() {
        given: "an invalid Accept value will be sent"
        def headers = [
                "X-PP-Groups": "customer;q=1.0",
                "X-PP-User": "user",
                "Accept": "application/unknown"]

        when:
        MessageChain messageChain = deproxy.makeRequest(
                url: reposeEndpoint + "/service2/limits",
                method: "GET",
                headers: headers)

        then: "a 406 is returned"
        messageChain.receivedResponse.code as Integer == SC_NOT_ACCEPTABLE

        and: "the origin service does not receive the request"
        messageChain.handlings.isEmpty()
    }
}
