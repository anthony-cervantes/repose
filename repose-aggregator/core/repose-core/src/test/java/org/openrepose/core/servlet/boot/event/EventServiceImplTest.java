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
package org.openrepose.core.servlet.boot.event;

import org.junit.Before;
import org.junit.Test;
import org.openrepose.core.services.event.Event;
import org.openrepose.core.services.event.EventDispatcher;
import org.openrepose.core.services.event.EventListener;
import org.openrepose.core.services.event.EventService;
import org.openrepose.core.services.event.EventServiceImpl;
import org.openrepose.core.services.event.PowerProxyEventKernel;
import org.openrepose.core.services.threading.impl.ThreadingServiceImpl;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class EventServiceImplTest {

    private EventService manager;
    private boolean eventFiredTracker;

    @Before
    public void standUp() {
        eventFiredTracker = false;
        manager = new EventServiceImpl();
    }

    @Test
    public void shouldRegisterListeners() throws Exception {
        final String expected = "expected";

        manager.listen(e -> {
            assertEquals("Event payload must match expected value", expected, e.payload());
            eventFiredTracker = true;
        }, TestEvent.ONE);

        manager.newEvent(TestEvent.ONE, expected);
        manager.nextDispatcher().dispatch();

        assertTrue("Event must be fired", eventFiredTracker);
    }

    @Test
    public void shouldUpdateListener() throws Exception {
        final String expected = "expected";

        final EventListener<TestEvent, String> listener = e -> {
            if (e.type() == TestEvent.ONE) {
                assertTrue("Event must be fired", eventFiredTracker);
            }

            if (e.type() == TestEvent.TWO) {
                assertEquals("Event payload must match expected value", expected, e.payload());
                eventFiredTracker = true;
            }
        };

        manager.listen(listener, TestEvent.ONE);
        manager.listen(e -> {}, TestEvent.class);

        manager.listen(listener, TestEvent.TWO);

        manager.newEvent(TestEvent.TWO, expected);
        manager.nextDispatcher().dispatch();

        manager.newEvent(TestEvent.ONE, expected);
        manager.nextDispatcher().dispatch();
    }

    @Test
    public void shouldSquelchIndividualEventsOnListener() throws Exception {
        final String expectedOne = "expectedOne", expectedTwo = "expectedTwo";

        final EventListener<TestEvent, String> listener = e -> {
            switch (e.type()) {
                case ONE:
                    if (eventFiredTracker) {
                        fail("Must not call squelched events");
                    }

                    assertEquals("Event payload must match expected value", expectedOne, e.payload());
                    eventFiredTracker = true;
                    break;

                case TWO:
                    assertEquals("Event payload must match expected value", expectedTwo, e.payload());
                    break;

                case THREE:
                    fail("Must not call squelched events");
                    break;
            }
        };

        manager.listen(listener, TestEvent.class);

        manager.newEvent(TestEvent.ONE, expectedOne);
        manager.nextDispatcher().dispatch();

        manager.squelch(listener, TestEvent.ONE, TestEvent.THREE);

        manager.newEvent(TestEvent.ONE, expectedTwo);
        manager.nextDispatcher().dispatch();

        manager.newEvent(TestEvent.TWO, expectedTwo);
        manager.nextDispatcher().dispatch();

        manager.newEvent(TestEvent.THREE, expectedTwo);
        manager.nextDispatcher().dispatch();

        assertTrue("Event must be fired", eventFiredTracker);
    }

    @Test
    public void shouldSquelchEventsForListeners() throws Exception {
        final EventListener<TestEvent, String> myListener = e -> eventFiredTracker = true;

        manager.listen(myListener, TestEvent.class);

        manager.newEvent(TestEvent.ONE, "");
        manager.nextDispatcher().dispatch();

        assertTrue("Event must be fired", eventFiredTracker);

        eventFiredTracker = false;

        manager.squelch(myListener, TestEvent.class);

        manager.newEvent(TestEvent.ONE, "");
        manager.nextDispatcher().dispatch();

        assertFalse("Event must not be fired once squelched", eventFiredTracker);
    }

    @Test
    public void shouldNotFailWhenRemovingNonExistentListener() {
        manager.squelch(null, TestEvent.ONE);
    }

    public enum TestEvent {
        ONE, TWO, THREE
    }

    @Test
    public void shouldDispatchEachSubscriptionOnlyOnceAndPreserveOrder() throws InterruptedException {
        AtomicInteger calls = new AtomicInteger();
        EventListener<TestEvent, String> listener = event -> calls.incrementAndGet();
        manager.listen(listener, TestEvent.ONE, TestEvent.ONE);
        manager.listen(listener, TestEvent.ONE, TestEvent.TWO);
        manager.newEvent(TestEvent.ONE, "first");
        manager.newEvent(TestEvent.TWO, "second");

        EventDispatcher first = manager.nextDispatcher();
        assertEquals("first", first.getEvent().payload());
        first.dispatch();
        assertEquals(1, calls.get());
        EventDispatcher second = manager.nextDispatcher();
        assertEquals("second", second.getEvent().payload());
        second.dispatch();
        assertEquals(2, calls.get());
    }

    @Test
    public void shouldLetListenersUnsubscribeDuringDispatch() throws InterruptedException {
        AtomicInteger calls = new AtomicInteger();
        class OneShot implements EventListener<TestEvent, String> {
            @Override
            public void onEvent(Event<TestEvent, String> event) {
                calls.incrementAndGet();
                manager.squelch(this, TestEvent.class);
            }
        }
        manager.listen(new OneShot(), TestEvent.class);
        manager.listen(new OneShot(), TestEvent.class);
        manager.newEvent(TestEvent.ONE, "");
        manager.newEvent(TestEvent.TWO, "");
        manager.nextDispatcher().dispatch();
        manager.nextDispatcher().dispatch();
        assertEquals(2, calls.get());
    }

    @Test
    public void shouldHandleEnumConstantsWithTheirOwnClassBodies() throws InterruptedException {
        manager.listen(event -> eventFiredTracker = true, OtherTestEvent.class);
        manager.newEvent(OtherTestEvent.EVENT_OCCURRED, "");
        manager.nextDispatcher().dispatch();
        assertTrue(eventFiredTracker);
    }

    @Test(timeout = 10000)
    public void shouldStopTheKernelWhileItWaitsForEvents() throws InterruptedException {
        AtomicReference<Thread> worker = new AtomicReference<>();
        PowerProxyEventKernel kernel = new PowerProxyEventKernel(manager, new ThreadingServiceImpl() {
            @Override
            public Thread newThread(Runnable task, String name) {
                Thread thread = super.newThread(task, name);
                thread.setDaemon(true);
                worker.set(thread);
                return thread;
            }
        });
        CountDownLatch delivered = new CountDownLatch(1);
        manager.listen(event -> delivered.countDown(), TestEvent.ONE);
        kernel.init();
        try {
            manager.newEvent(TestEvent.ONE, "");
            assertTrue(delivered.await(5, TimeUnit.SECONDS));
            kernel.destroy();
            assertFalse(worker.get().isAlive());
            kernel.destroy();
        } finally {
            worker.get().interrupt();
        }
    }

    @Test
    public void shouldBlockWhenNoEventsAreAvailable() throws InterruptedException {
        final OtherTestEvent sentEvent = OtherTestEvent.EVENT_OCCURRED;
        final AtomicReference<Enum> receivedEvent = new AtomicReference<>();
        final AtomicReference<Exception> listenerException = new AtomicReference<>();

        final Thread listener = new Thread(() -> {
            try {
                final EventDispatcher dispatcher = manager.nextDispatcher();
                receivedEvent.set(dispatcher.getEvent().type());
            } catch (Exception ex) {
                listenerException.set(ex);
            }
        }, "Testing thread");

        listener.start();

        for (int i = 0; listener.getState() == Thread.State.RUNNABLE && i < 5; i++) {
            Thread.sleep(500);
        }

        assertEquals("Dispatcher thread must be waiting for further assertions to be valid", Thread.State.WAITING, listener.getState());

        manager.newEvent(sentEvent, "");

        for (int i = 0; listener.getState() != Thread.State.TERMINATED && i < 5; i++) {
            Thread.sleep(500);
        }

        assertEquals("Dispatcher thread must exit successfully", Thread.State.TERMINATED, listener.getState());
        assertNull("Exception caught in listener thread.", listenerException.get());
        assertEquals("Event type received by listener did not match.", sentEvent, receivedEvent.get());
    }

    public enum OtherTestEvent {
        EVENT_OCCURRED { }
    }
}
