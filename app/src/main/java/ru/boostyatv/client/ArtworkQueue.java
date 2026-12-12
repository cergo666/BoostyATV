package ru.boostyatv.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Owned by the UI thread. Only submit work that can start now, so a fast scroll
 * can replace the speculative window without waiting behind stale downloads.
 */
final class ArtworkQueue<K, V> {
    private final int parallelism;
    private final Executor workers;
    private final Executor featured;
    private final Executor ui;
    private final Function<K, V> load;
    private final Map<K, List<Consumer<V>>> running = new HashMap<>();
    private final Map<K, List<Consumer<V>>> visible = new LinkedHashMap<>();
    private final Set<K> ahead = new LinkedHashSet<>();
    private int busy;
    private boolean closed;

    ArtworkQueue(int parallelism, Executor workers, Executor featured, Executor ui, Function<K, V> load) {
        this.parallelism = parallelism;
        this.workers = workers;
        this.featured = featured;
        this.ui = ui;
        this.load = load;
    }

    void prefetch(Iterable<K> keys) {
        if (closed) return;
        ahead.clear();
        for (K key : keys) {
            if (!running.containsKey(key) && !visible.containsKey(key)) ahead.add(key);
        }
        drain();
    }

    Runnable request(K key, boolean priority, Consumer<V> consumer) {
        if (closed) return () -> {};
        List<Consumer<V>> listeners = running.get(key);
        if (listeners == null) {
            ahead.remove(key);
            listeners = visible.computeIfAbsent(key, ignored -> new ArrayList<>());
        }
        listeners.add(consumer);
        if (priority && visible.remove(key) != null) start(key, listeners, true);
        else drain();
        List<Consumer<V>> subscription = listeners;
        return () -> {
            subscription.remove(consumer);
            if (subscription.isEmpty() && visible.get(key) == subscription) visible.remove(key);
        };
    }

    private void drain() {
        while (busy < parallelism && !visible.isEmpty()) {
            K key = visible.keySet().iterator().next();
            start(key, visible.remove(key), false);
        }
        // Keep capacity for an unexpected jump or reversal, even on a cold cache.
        while (busy < parallelism - 1 && !ahead.isEmpty()) {
            K key = ahead.iterator().next();
            ahead.remove(key);
            start(key, new ArrayList<>(), false);
        }
    }

    private void start(K key, List<Consumer<V>> listeners, boolean priority) {
        running.put(key, listeners);
        if (!priority) busy++;
        CompletableFuture.supplyAsync(() -> load.apply(key), priority ? featured : workers)
            .whenCompleteAsync((value, error) -> {
                if (closed) return;
                running.remove(key);
                if (!priority) busy--;
                drain();
                if (value != null) listeners.forEach(callback -> callback.accept(value));
            }, ui);
    }

    void close() {
        closed = true;
        running.values().forEach(List::clear);
        running.clear();
        visible.clear();
        ahead.clear();
    }
}
