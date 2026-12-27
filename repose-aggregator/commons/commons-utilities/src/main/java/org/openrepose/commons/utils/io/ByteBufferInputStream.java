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
package org.openrepose.commons.utils.io;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import org.openrepose.commons.utils.io.buffer.ByteBuffer;

import java.io.IOException;
import java.util.Objects;

public class ByteBufferInputStream extends ServletInputStream {

    private final ByteBuffer sharedBuffer;
    private volatile boolean closed;

    public ByteBufferInputStream(ByteBuffer sharedBuffer) {
        this.sharedBuffer = sharedBuffer;
    }

    private void checkForClosedStream() throws IOException {
        if (closed) {
            throw new IOException("InputStream has been closed. Further operations are prohibited");
        }
    }

    @Override
    public int available() throws IOException {
        checkForClosedStream();
        return sharedBuffer.available();
    }

    @Override
    public boolean isFinished() {
        return closed || sharedBuffer.available() == 0;
    }

    @Override
    public boolean isReady() {
        return !closed;
    }

    @Override
    public void setReadListener(ReadListener listener) {
        throw new IllegalStateException("Byte buffer input streams support blocking I/O only");
    }

    @Override
    public void close() throws IOException {
        closed = true;
    }

    @Override
    public int read() throws IOException {
        checkForClosedStream();
        // The buffer uses the same signed byte for 0xff and EOF.
        synchronized (sharedBuffer) {
            return sharedBuffer.available() == 0 ? -1 : Byte.toUnsignedInt(sharedBuffer.get());
        }
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        checkForClosedStream();
        Objects.checkFromIndexSize(off, len, b.length);
        if (len == 0) {
            return 0;
        }
        int count = sharedBuffer.get(b, off, len);
        return count == 0 ? -1 : count;
    }

    @Override
    public long skip(long n) throws IOException {
        checkForClosedStream();
        long skipped = 0;
        while (skipped < n) {
            int count = sharedBuffer.skip((int) Math.min(Integer.MAX_VALUE, n - skipped));
            if (count <= 0) {
                break;
            }
            skipped += count;
        }
        return skipped;
    }
}
