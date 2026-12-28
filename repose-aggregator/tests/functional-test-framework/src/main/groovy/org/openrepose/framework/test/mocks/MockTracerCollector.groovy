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
package org.openrepose.framework.test.mocks

import io.jaegertracing.thriftjava.Batch
import org.apache.thrift.TDeserializer
import org.rackspace.deproxy.Request
import org.rackspace.deproxy.Response

import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList

/** The Jaeger HTTP sender posts binary Thrift batches on a background thread. */
class MockTracerCollector {
    final List<Batch> batches = new CopyOnWriteArrayList<>()
    final Closure<Response> handler = this.&handleRequest

    Response handleRequest(Request request) {
        byte[] body = request.body instanceof String ?
            request.body.getBytes(StandardCharsets.ISO_8859_1) : request.body as byte[]
        def batch = new Batch()
        new TDeserializer().deserialize(batch, body)
        batches.add(batch)
        new Response(200, 'OK')
    }
}
