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
package esa.mo.mc.testbed;

import java.util.Arrays;

/**
 * Counts the threads that run a periodic task, such as the report of a
 * parameter, or that wait until it is due.
 */
public final class PeriodicThreads {

    private PeriodicThreads() {
    }

    /**
     * Counts the threads at this moment.
     *
     * @return the number of threads
     */
    public static long count() {
        return Thread.getAllStackTraces().values().stream()
                .filter(stack -> Arrays.stream(stack).anyMatch(call -> call.getClassName()
                        .startsWith("java.util.concurrent.ScheduledThreadPoolExecutor")))
                .count();
    }

    /**
     * Gives the threads some time to end, and counts those that are left.
     *
     * @param before how many threads there were before
     * @return how many more there are now
     * @throws InterruptedException if the wait is interrupted
     */
    public static long countLeft(final long before) throws InterruptedException {
        long now = count();
        for (int i = 0; i < 100 && now > before; i++) {
            Thread.sleep(20);
            now = count();
        }
        return Math.max(0, now - before);
    }

    /**
     * Waits until a periodic task waits for a lock that another thread has.
     *
     * @param name the beginning of the name of the thread
     * @throws InterruptedException if the wait is interrupted
     * @throws IllegalStateException if the task does not wait for a lock
     */
    public static void waitUntilBlocked(final String name) throws InterruptedException {
        for (int i = 0; i < 2000; i++) {
            if (Thread.getAllStackTraces().keySet().stream().anyMatch(thread
                    -> thread.getName().startsWith(name) && thread.getState() == Thread.State.BLOCKED)) {
                return;
            }
            Thread.sleep(5);
        }
        throw new IllegalStateException("No thread waits for a lock: " + name);
    }
}
