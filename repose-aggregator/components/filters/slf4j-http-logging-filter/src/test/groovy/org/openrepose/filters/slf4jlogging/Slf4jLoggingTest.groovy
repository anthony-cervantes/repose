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
package org.openrepose.filters.slf4jlogging

import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.test.appender.ListAppender
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.filters.slf4jlogging.config.FormatElement
import org.openrepose.filters.slf4jlogging.config.Slf4JHttpLog
import org.openrepose.filters.slf4jlogging.config.Slf4JHttpLoggingConfig
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import spock.lang.Specification

class Slf4jLoggingTest extends Specification {
    private static final String FORMAT = '%a\\t%A\\t%b\\t%B\\t%h\\t%m\\t%p\\t%q\\t%t\\t%s\\t%u\\t%U\\t%{Accept}i\\t%r\\t%H\\t%{X-Result}o\\t%D\\t%T\\t%M'
    private final filter = new Slf4jHttpLoggingFilter(Stub(ConfigurationService))
    private final request = new MockHttpServletRequest('GET', '/orders/123')
    private final response = new MockHttpServletResponse()
    private final chain = new MockFilterChain()

    def setup() {
        (0..3).each { appender(it).clear() }
        request.serverName = 'www.example.com'
        request.remoteHost = '10.10.220.221'
        request.localAddr = '10.10.220.220'
        request.localPort = 12345
        request.queryString = 'limit=10'
        request.addHeader('Accept', 'application/xml')
        request.addHeader('X-PP-User', 'customer')
        response.addHeader('X-Result', 'created')
    }

    def "log the request and response fields using a format #source"() {
        given:
        configure(log)
        response.setContentLength(10)

        when:
        filter.doFilter(request, response, chain)

        then:
        chain.request.is(request)
        chain.response.is(response)
        def fields = message(0).split('\\t', -1).toList()
        fields[0..7] == ['127.0.0.1', '10.10.220.220', '10', '10', '10.10.220.221', 'GET', '12345', 'limit=10']
        fields[8]
        fields[9..15] == ['200', 'customer', 'http://www.example.com/orders/123', 'application/xml',
                          'GET /orders/123 HTTP/1.1', 'HTTP/1.1', 'created']
        // No timing attribute or Repose-specific reason phrase was supplied.
        fields[16..-1] == ['', '', '']

        where:
        source      | log
        'attribute' | new Slf4JHttpLog(id: 'Logger0', format: FORMAT)
        'element'   | element(FORMAT)
    }

    def "format multiline log entries with crush=#crush and text #text"() {
        given:
        configure(element(text, crush))

        when:
        filter.doFilter(request, response, chain)

        then:
        chain.request.is(request)
        message(0) == expected

        where:
        text                             | crush || expected
        'more\nthan\none\nline'          | false || 'more\nthan\none\nline'
        ' \n  more\nthan\none\nline \n ' | false || 'more\nthan\none\nline'
        'more \r\n than\tone\n line'     | true  || 'more than\tone line'
        'more\nthan\rone\r\nline'        | true  || 'more than one line'
    }

    def "use only the currently configured loggers and their own formats"() {
        given:
        configure(element('old'))
        configure(new Slf4JHttpLog(id: 'Logger1', format: '%r'),
                  new Slf4JHttpLog(id: 'Logger2', format: '%m'),
                  new Slf4JHttpLog(id: 'Logger3', format: '%a'))

        when:
        filter.doFilter(request, response, chain)

        then:
        chain.request.is(request)
        appender(0).events.empty
        message(1) == 'GET /orders/123 HTTP/1.1'
        message(2) == 'GET'
        message(3) == '127.0.0.1'
    }

    def "distinguish an unknown content length from a zero-byte response for #length"() {
        given:
        configure(element('%b %B'))
        if (length != null) {
            response.setContentLength(length)
        }

        when:
        filter.doFilter(request, response, chain)

        then:
        message(0) == expected

        where:
        length || expected
        null   || '-1 -1'
        0      || '- 0'
    }

    def "return service unavailable until the first configuration arrives"() {
        when:
        filter.doFilter(request, response, chain)

        then:
        response.status == 503
        chain.request == null
        appender(0).events.empty
    }

    private void configure(Slf4JHttpLog... logs) {
        def config = new Slf4JHttpLoggingConfig()
        config.getSlf4JHttpLog().addAll(logs.toList())
        filter.configurationUpdated(config)
    }

    private static Slf4JHttpLog element(String value, boolean crush = false) {
        new Slf4JHttpLog(id: 'Logger0', formatElement: new FormatElement(value: value, crush: crush))
    }

    private static ListAppender appender(int id) {
        LogManager.getContext(false).configuration.getAppender("List$id")
    }

    private static String message(int id) {
        def events = appender(id).events
        assert events.size() == 1
        events.first().message.formattedMessage
    }
}
