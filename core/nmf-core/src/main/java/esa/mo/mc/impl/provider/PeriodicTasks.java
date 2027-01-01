/* ----------------------------------------------------------------------------
 * Copyright (C) 2027      European Space Agency
 *                         European Space Operations Centre
 *                         Darmstadt
 *                         Germany
 * ----------------------------------------------------------------------------
 * System                : ESA NanoSat MO Framework
 * ----------------------------------------------------------------------------
 * Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4
 * You may not use this file except in compliance with the License.
 *
 * Except as expressly set forth in this License, the Software is provided to
 * You on an "as is" basis and without warranties of any kind, including without
 * limitation merchantability, fitness for a particular purpose, absence of
 * defects or errors, accuracy or non-infringement of intellectual property rights.
 *
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * ----------------------------------------------------------------------------
 */
package esa.mo.mc.impl.provider;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * Tasks that run periodically, such as the reports of the parameters, with at
 * most one for each key. Each task has a thread of its own, so that a slow one
 * does not delay the others, and the thread ends with its task.
 * <p>
 * To start a task only if it is still needed, the check and the start must be
 * in one block that is synchronized on this object. Otherwise, if another
 * thread stops the task between the two, it starts all the same.
 *
 * @param <K> the type of the keys
 */
final class PeriodicTasks<K> {

    /** Long enough to read the values of a report and to store them. */
    static final long MAX_WAIT_MS = 1_000;

    private final String name;
    private final Map<K, ScheduledExecutorService> tasks = new HashMap<>();

    /**
     * Creates the object, with no task yet.
     *
     * @param name the name of the threads, which is followed by the key
     */
    PeriodicTasks(final String name) {
        this.name = name;
    }

    /**
     * Starts a task, which replaces the one that has the same key, if any.
     *
     * @param key the key of the task
     * @param task what to run
     * @param delay the time until the first run, in milliseconds
     * @param period the time from one run to the next, in milliseconds
     */
    synchronized void start(final K key, final Runnable task, final long delay, final long period) {
        this.stop(key);
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(
                runnable -> new Thread(runnable, name + "_" + key));
        tasks.put(key, executor);
        executor.scheduleAtFixedRate(task, delay, period, TimeUnit.MILLISECONDS);
    }

    /**
     * Stops a task, if there is one with this key. A run that has begun is not
     * interrupted, because the value that it stores could be lost.
     *
     * @param key the key of the task
     */
    synchronized void stop(final K key) {
        ScheduledExecutorService executor = tasks.remove(key);
        if (executor != null) {
            executor.shutdown();
        }
    }

    /**
     * Stops all the tasks whose key fulfils a condition.
     *
     * @param condition the condition
     */
    synchronized void stopIf(final Predicate<K> condition) {
        for (K key : List.copyOf(tasks.keySet())) {
            if (condition.test(key)) {
                this.stop(key);
            }
        }
    }

    private synchronized List<ScheduledExecutorService> stopAll() {
        List<ScheduledExecutorService> stopped = List.copyOf(tasks.values());
        this.stopIf(key -> true);
        return stopped;
    }

    /**
     * Stops all the tasks of several objects, and waits until the runs that
     * have begun end.
     * <p>
     * It stops all of them before it waits, because a run can wait for a lock
     * that other tasks take again and again until they are stopped.
     *
     * @param groups the objects
     * @param timeout the maximum time to wait for all of them together, in
     * milliseconds
     */
    static void stopAll(final List<PeriodicTasks<?>> groups, final long timeout) {
        List<ScheduledExecutorService> stopped = new ArrayList<>();
        for (PeriodicTasks<?> group : groups) {
            stopped.addAll(group.stopAll());
        }

        // Not in a synchronized block: a run that starts another task could not end
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
        try {
            for (ScheduledExecutorService executor : stopped) {
                executor.awaitTermination(end - System.nanoTime(), TimeUnit.NANOSECONDS);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
