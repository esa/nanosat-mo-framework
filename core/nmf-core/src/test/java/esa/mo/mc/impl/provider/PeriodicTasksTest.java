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

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;

/**
 * Tests that no thread is left of a periodic task that was stopped or replaced.
 */
public class PeriodicTasksTest {

    private static final String NAME = "PeriodicTasksTest";

    private final PeriodicTasks<Long> tasks = new PeriodicTasks<>(NAME);

    @After
    public void stopAll() {
        tasks.stopIf(key -> true);
    }

    @Test
    public void aTaskRunsPeriodicallyUntilItIsStopped() throws Exception {
        CountDownLatch runs = new CountDownLatch(3);
        tasks.start(1L, runs::countDown, 0, 5);
        Assert.assertTrue("The task must run periodically", runs.await(5, TimeUnit.SECONDS));
        tasks.stop(1L);
        tasks.stop(1L); // It is stopped already
        assertThreadsLeft(0);
    }

    @Test
    public void aTaskReplacesTheOneWithTheSameKey() throws Exception {
        AtomicInteger replaced = new AtomicInteger();
        for (int i = 0; i < 20; i++) {
            tasks.start(1L, replaced::incrementAndGet, 1000, 1000);
        }
        CountDownLatch runs = new CountDownLatch(3);
        tasks.start(1L, runs::countDown, 0, 5);
        Assert.assertTrue("The last task must run", runs.await(5, TimeUnit.SECONDS));
        assertThreadsLeft(1);
        Assert.assertEquals("A replaced task must not run any more", 0, replaced.get());
    }

    @Test
    public void onlyTheTasksThatFulfilTheConditionAreStopped() throws Exception {
        Set<Long> ran = ConcurrentHashMap.newKeySet();
        for (long i = 1; i <= 4; i++) {
            final Long key = i;
            tasks.start(key, () -> ran.add(key), 200, 1000);
        }
        tasks.stopIf(key -> key % 2 == 0);
        assertThreadsLeft(2);
        Thread.sleep(300);
        Assert.assertEquals("The other tasks must go on", Set.of(1L, 3L), ran);
    }

    /**
     * An interrupted run can lose the value that it is storing in the Archive.
     */
    @Test
    public void aRunThatHasBegunIsNotInterrupted() throws Exception {
        CountDownLatch begun = new CountDownLatch(1);
        CountDownLatch ended = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean();
        tasks.start(1L, () -> {
            begun.countDown();
            try {
                Thread.sleep(100);
            } catch (InterruptedException ex) {
                interrupted.set(true);
            }
            ended.countDown();
        }, 0, 1000);
        Assert.assertTrue(begun.await(5, TimeUnit.SECONDS));
        tasks.stop(1L);
        Assert.assertTrue(ended.await(5, TimeUnit.SECONDS));
        Assert.assertFalse("The run must not be interrupted", interrupted.get());
        assertThreadsLeft(0);
    }

    @Test
    public void stopAllWaitsForARunThatHasBegun() throws Exception {
        CountDownLatch begun = new CountDownLatch(1);
        AtomicBoolean ended = new AtomicBoolean();
        tasks.start(1L, () -> {
            begun.countDown();
            try {
                Thread.sleep(100);
            } catch (InterruptedException ex) {
                return;
            }
            ended.set(true);
        }, 0, 1000);
        tasks.start(2L, () -> { }, 1000, 1000);
        Assert.assertTrue(begun.await(5, TimeUnit.SECONDS));
        PeriodicTasks.stopAll(List.of(tasks), 5_000);
        Assert.assertTrue("The run must have ended", ended.get());
        assertThreadsLeft(0);
    }

    @Test(timeout = 20_000)
    public void stopAllDoesNotWaitLongerThanTheTimeout() throws Exception {
        CountDownLatch begun = new CountDownLatch(1);
        CountDownLatch released = new CountDownLatch(1);
        tasks.start(1L, () -> {
            begun.countDown();
            try {
                released.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }, 0, 1000);
        Assert.assertTrue(begun.await(5, TimeUnit.SECONDS));
        long start = System.nanoTime();
        PeriodicTasks.stopAll(List.of(tasks), 50);
        long waited = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        Assert.assertTrue("It waited for " + waited + " ms", waited >= 50 && waited < 5_000);
        assertThreadsLeft(1); // The run goes on
        released.countDown();
        assertThreadsLeft(0);
    }

    @Test(timeout = 20_000)
    public void stopAllStopsEverythingBeforeItWaits() throws Exception {
        PeriodicTasks<Long> others = new PeriodicTasks<>("Other" + NAME);
        others.start(1L, () -> { }, 0, 1);
        CountDownLatch begun = new CountDownLatch(1);
        tasks.start(1L, () -> { // Like a report that waits for the lock of a sample
            begun.countDown();
            while (threads("Other" + NAME) > 0) {
                LockSupport.parkNanos(1_000_000);
            }
        }, 0, 1000);
        Assert.assertTrue(begun.await(5, TimeUnit.SECONDS));
        long start = System.nanoTime();
        PeriodicTasks.stopAll(List.of(tasks, others), 10_000);
        long waited = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        Assert.assertTrue("It waited for " + waited + " ms", waited < 5_000);
        assertThreadsLeft(0);
    }

    private static void assertThreadsLeft(final long expected) throws InterruptedException {
        for (int i = 0; i < 250 && threads() != expected; i++) {
            Thread.sleep(20);
        }
        Assert.assertEquals("The threads of the tasks that are left", expected, threads());
    }

    private static long threads() {
        return threads(NAME);
    }

    private static long threads(final String name) {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().startsWith(name + "_")).count();
    }
}
