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

import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.runners.Enclosed;
import org.junit.runner.RunWith;
import org.openrepose.commons.utils.io.buffer.ByteBuffer;
import org.openrepose.commons.utils.io.buffer.CyclicByteBuffer;

import java.io.IOException;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(Enclosed.class)
public class ByteBufferInputStreamTest {

    public static class WhenStreamIsClosed {
        private final ByteBufferInputStream stream = new ByteBufferInputStream(new CyclicByteBuffer());

        @Before
        public void setUp() throws IOException {
            stream.close();
        }

        @Test(expected = IOException.class)
        public void shouldThrowExceptionWhenReading() throws IOException {
            stream.read();
        }

        @Test(expected = IOException.class)
        public void shouldThrowExceptionWhenReadingByteBuffer() throws IOException {
            stream.read(new byte[0]);
        }

        @Test(expected = IOException.class)
        public void shouldThrowExceptionWhenReadingByteBufferWithOffset() throws IOException {
            stream.read(new byte[1], 0, 1);
        }

        @Test(expected = IOException.class)
        public void shouldThrowExceptionWhenSkipping() throws IOException {
            stream.skip(0);
        }

        @Test(expected = IOException.class)
        public void shouldThrowExceptionWhenCheckingAvailable() throws IOException {
            stream.available();
        }

        @Test
        public void shouldAllowRepeatedClose() throws IOException {
            stream.close();
            assertTrue(stream.isFinished());
            assertFalse(stream.isReady());
        }
    }

    public static class WhenSkippingData {
        private final ByteBuffer buffer = mock(ByteBuffer.class);
        private final ByteBufferInputStream stream = new ByteBufferInputStream(buffer);

        @Test
        public void shouldIgnoreZeroSkip() throws IOException {
            assertEquals(0, stream.skip(0));
            verifyNoInteractions(buffer);
        }

        @Test
        public void shouldIgnoreNegativeSkip() throws IOException {
            assertEquals(0, stream.skip(-10));
            verifyNoInteractions(buffer);
        }

        @Test
        public void shouldExitIfZeroSkipped() throws IOException {
            assertEquals(0, stream.skip(42));
            verify(buffer).skip(42);
        }

        @Test
        public void shouldPassSkipValueToBuffer() throws IOException {
            when(buffer.skip(10)).thenReturn(10);
            assertEquals(10, stream.skip(10));
            verify(buffer).skip(10);
        }

        @Test
        public void shouldCallSkipUntilTotalBytesSkipped() throws IOException {
            when(buffer.skip(anyInt())).thenReturn(10);
            assertEquals(100, stream.skip(100));
            verify(buffer, times(10)).skip(anyInt());
        }

        @Test
        public void shouldNotSkipMoreThanMaxIntBytesAtOnce() throws IOException {
            when(buffer.skip(anyInt())).thenAnswer(call -> call.getArgument(0));
            long expected = 3L * Integer.MAX_VALUE + 1;
            assertEquals(expected, stream.skip(expected));
            verify(buffer, times(3)).skip(Integer.MAX_VALUE);
            verify(buffer).skip(1);
        }

        @Test
        public void shouldStopAtTheEndOfTheBuffer() throws IOException {
            ByteBuffer data = new CyclicByteBuffer();
            data.put(new byte[]{1, 2, 3});
            ByteBufferInputStream input = new ByteBufferInputStream(data);
            assertEquals(3, input.skip(10));
            assertEquals(-1, input.read());
        }
    }

    public static class WhenReadingData {
        private final ByteBuffer buffer = new CyclicByteBuffer();
        private final ByteBufferInputStream stream = new ByteBufferInputStream(buffer);

        @Test
        public void shouldStopReadingOnNoBytesRemaining() throws IOException {
            buffer.put(new byte[]{1, 2, 3});
            assertArrayEquals(new byte[]{1, 2, 3}, stream.readAllBytes());
            assertTrue(stream.isFinished());
            assertEquals(-1, stream.read());
            assertEquals(-1, stream.read(new byte[1]));
        }

        @Test
        public void shouldNotSupportMark() {
            assertFalse(stream.markSupported());
        }

        @Test
        public void shouldReturnAvailableIfSourceHasDataAvailable() throws IOException {
            buffer.put(new byte[10]);
            assertEquals(10, stream.available());
            assertFalse(stream.isFinished());
        }

        @Test
        public void shouldReturnOneByteWhenReading() throws IOException {
            buffer.put((byte) 1);
            assertEquals(1, stream.read());
        }

        @Test
        public void shouldDistinguishEveryUnsignedByteFromTheEndOfStream() throws IOException {
            for (int value = 0; value < 256; value++) {
                buffer.put((byte) value);
            }
            for (int value = 0; value < 256; value++) {
                assertEquals(value, stream.read());
            }
            assertEquals(-1, stream.read());
        }

        @Test
        public void shouldFillByteArray() throws IOException {
            byte[] expected = {0, 1, 2, 3, 4};
            buffer.put(expected);
            byte[] actual = new byte[expected.length];
            assertEquals(expected.length, stream.read(actual));
            assertArrayEquals(expected, actual);
        }

        @Test
        public void shouldPassOffsetAndLength() throws IOException {
            buffer.put(new byte[]{1, 2, 3, 4});
            byte[] bytes = new byte[5];
            assertEquals(2, stream.read(bytes, 2, 2));
            assertArrayEquals(new byte[]{0, 0, 1, 2, 0}, bytes);
            assertEquals(3, stream.read());
        }

        @Test
        public void shouldReturnZeroForAnEmptyReadEvenAtEndOfStream() throws IOException {
            assertEquals(0, stream.read(new byte[0]));
            buffer.put((byte) 42);
            assertEquals(0, stream.read(new byte[1], 1, 0));
            assertEquals(42, stream.read());
        }

        @Test
        public void shouldRejectInvalidOffsetsEvenAtEndOfStream() {
            byte[] bytes = new byte[2];
            assertThrows(IndexOutOfBoundsException.class, () -> stream.read(bytes, -1, 1));
            assertThrows(IndexOutOfBoundsException.class, () -> stream.read(bytes, 1, 2));
            assertThrows(IndexOutOfBoundsException.class, () -> stream.read(bytes, 0, -1));
        }
    }
}
