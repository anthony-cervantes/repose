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
package org.openrepose.commons.utils.io.buffer;

import java.io.IOException;
import java.util.Objects;

/** A growable FIFO. The readable bytes start at head and may wrap once. */
public class CyclicByteBuffer implements ByteBuffer {

    private static final ByteArrayProvider DEFAULT_BYTE_ARRAY_PROVIDER = HeapspaceByteArrayProvider.getInstance();
    private static final int DEFAULT_BUFFER_SIZE = 2048;

    private final int initialSize;
    private final ByteArrayProvider byteArrayProvider;
    private byte[] buffer;
    private int head;
    private int size;

    public CyclicByteBuffer() {
        this(DEFAULT_BUFFER_SIZE, false);
    }

    public CyclicByteBuffer(int initialSize, boolean lazyAllocate) {
        this(DEFAULT_BYTE_ARRAY_PROVIDER, initialSize, 0, 0, false, lazyAllocate);
    }

    public CyclicByteBuffer(ByteArrayProvider byteArrayProvider) {
        this(byteArrayProvider, DEFAULT_BUFFER_SIZE, 0, 0, false, false);
    }

    protected CyclicByteBuffer(ByteArrayProvider provider, int allocationSize, int nextWritableIndex,
                               int nextReadableIndex, boolean hasElements, boolean lazyAllocate) {
        byteArrayProvider = provider;
        initialSize = allocationSize;
        head = nextReadableIndex;
        size = nextWritableIndex - nextReadableIndex;
        if (size < 0 || (size == 0 && hasElements)) {
            size += allocationSize;
        }
        if (!lazyAllocate) {
            buffer = provider.allocate(initialSize);
        }
    }

    public CyclicByteBuffer(ByteArrayProvider provider, CyclicByteBuffer source) {
        this(provider, Math.max(DEFAULT_BUFFER_SIZE, source.size), 0, 0, false, source.buffer == null);
        size = source.size;
        if (size > 0) {
            source.copyTo(buffer, 0, size);
        }
    }

    public void allocate() {
        if (buffer == null) {
            buffer = byteArrayProvider.allocate(initialSize);
        }
    }

    @Override
    public void clear() {
        head = 0;
        size = 0;
    }

    @Override
    public int available() {
        return size;
    }

    @Override
    public int remaining() {
        return (buffer == null ? initialSize : buffer.length) - size;
    }

    private int index(int offset) {
        int beforeWrap = buffer.length - head;
        return offset < beforeWrap ? head + offset : offset - beforeWrap;
    }

    private void copyTo(byte[] destination, int offset, int count) {
        int first = Math.min(count, buffer.length - head);
        System.arraycopy(buffer, head, destination, offset, first);
        if (first < count) {
            System.arraycopy(buffer, 0, destination, offset + first, count - first);
        }
    }

    private void ensureCapacity(int extra) {
        int required = Math.addExact(size, extra);
        if (buffer == null) {
            buffer = byteArrayProvider.allocate(Math.max(initialSize, required));
        } else if (required > buffer.length) {
            int capacity = (int) Math.min(Integer.MAX_VALUE, Math.max(required, 2L * buffer.length));
            byte[] replacement = byteArrayProvider.allocate(capacity);
            copyTo(replacement, 0, size);
            buffer = replacement;
            head = 0;
        }
    }

    @Override
    public int skip(int len) {
        int count = Math.min(size, Math.max(0, len));
        if (count > 0) {
            head = index(count);
            size -= count;
        }
        return count;
    }

    @Override
    public int put(byte[] b, int off, int len) {
        Objects.checkFromIndexSize(off, len, b.length);
        if (len == 0) {
            return 0;
        }
        ensureCapacity(len);
        int tail = index(size);
        int first = Math.min(len, buffer.length - tail);
        System.arraycopy(b, off, buffer, tail, first);
        if (first < len) {
            System.arraycopy(b, off + first, buffer, 0, len - first);
        }
        size += len;
        return len;
    }

    @Override
    public int get(byte[] b, int off, int len) {
        Objects.checkFromIndexSize(off, len, b.length);
        int count = Math.min(size, len);
        if (count > 0) {
            copyTo(b, off, count);
            skip(count);
        }
        return count;
    }

    @Override
    public void put(byte b) {
        ensureCapacity(1);
        buffer[index(size)] = b;
        size++;
    }

    @Override
    public byte get() {
        if (size == 0) {
            return -1;
        }
        byte value = buffer[head];
        skip(1);
        return value;
    }

    @Override
    public int get(byte[] b) throws IOException {
        return get(b, 0, b.length);
    }

    @Override
    public int put(byte[] b) throws IOException {
        return put(b, 0, b.length);
    }

    @Override
    public ByteBuffer copy() {
        return new CyclicByteBuffer(byteArrayProvider, this);
    }
}
