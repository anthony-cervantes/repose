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
package org.openrepose.core.services.event;

import org.openrepose.core.services.event.impl.SimpleEvent;

import jakarta.inject.Named;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

@Named
public class EventServiceImpl implements EventService {
    private final BlockingQueue<Event<?, ?>> queue = new LinkedBlockingQueue<>();
    private final Map<Enum<?>, Set<EventListener<?, ?>>> subscriptions = new HashMap<>();

    @Override
    public void newEvent(Enum type, Object payload) {
        queue.add(new SimpleEvent<>(type, payload, this));
    }

    @Override
    public EventDispatcher nextDispatcher() throws InterruptedException {
        Event<?, ?> event = queue.take();
        return new EventDispatcher() {
            @Override
            public Event<?, ?> getEvent() {
                return event;
            }

            @Override
            @SuppressWarnings({"rawtypes", "unchecked"})
            public void dispatch() {
                // Listeners may change subscriptions during a callback. Never hold the registry lock here.
                for (EventListener listener : listenersFor(event.type())) {
                    listener.onEvent(event);
                }
            }
        };
    }

    private synchronized List<EventListener<?, ?>> listenersFor(Enum<?> type) {
        return List.copyOf(subscriptions.getOrDefault(type, Set.of()));
    }

    @Override
    public <T extends Enum> void listen(EventListener<T, ?> listener, Class<T> events) {
        listen(listener, events.getEnumConstants());
    }

    @Override
    public synchronized <T extends Enum> void listen(EventListener<T, ?> listener, T... events) {
        if (events == null || events.length == 0) {
            throw new IllegalArgumentException("Must subscribe to at least one event type");
        }

        for (T event : events) {
            if (event != null) {
                subscriptions.computeIfAbsent(event, ignored -> Collections.newSetFromMap(new IdentityHashMap<>()))
                    .add(listener);
            }
        }
    }

    @Override
    public <T extends Enum> void squelch(EventListener<T, ?> listener, Class<T> events) {
        squelch(listener, events.getEnumConstants());
    }

    @Override
    public synchronized <T extends Enum> void squelch(EventListener<T, ?> listener, T... events) {
        if (events == null || events.length == 0) {
            throw new IllegalArgumentException("Must unsubscribe from at least one event type");
        }

        for (T event : events) {
            Set<EventListener<?, ?>> listeners = subscriptions.get(event);
            if (listeners != null && listeners.remove(listener) && listeners.isEmpty()) {
                subscriptions.remove(event);
            }
        }
    }
}
