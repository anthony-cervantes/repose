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

import io.jaegertracing.agent.thrift.Agent
import io.jaegertracing.thriftjava.Batch
import org.apache.thrift.protocol.TCompactProtocol
import org.apache.thrift.transport.TMemoryInputTransport

/** Receives the Jaeger agent's compact Thrift messages on the configured UDP port. */
class MockTracerAgent implements Closeable {
    private final DatagramSocket socket

    MockTracerAgent(int port) {
        socket = new DatagramSocket(port, InetAddress.getByName('localhost'))
        socket.soTimeout = 5000
    }

    Batch receiveBatch() {
        byte[] data = new byte[65535]
        def packet = new DatagramPacket(data, data.length)
        socket.receive(packet)

        def protocol = new TCompactProtocol(new TMemoryInputTransport(data, 0, packet.length))
        assert protocol.readMessageBegin().name == 'emitBatch'
        def args = new Agent.emitBatch_args()
        args.read(protocol)
        protocol.readMessageEnd()
        args.batch
    }

    @Override
    void close() {
        socket.close()
    }
}
