package de.erethon.factions.data.db;

import de.erethon.factions.data.db.WriteQueue.Key;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WriteQueueTest {

    private static final Key A = new Key("f_factions", 1), B = new Key("f_factions", 2), PLAYER = new Key("f_players", 1);

    private final List<String> written = Collections.synchronizedList(new ArrayList<>());
    private final List<String> errors = Collections.synchronizedList(new ArrayList<>());
    private final Deque<Runnable> tasks = new ArrayDeque<>();
    private final WriteQueue queue = new WriteQueue(tasks::add, 0, errors::add);

    @Test
    void newerStateReplacesTheWaitingOne() {
        queue.submit(A, () -> written.add("a1"));
        queue.submit(B, () -> written.add("b1"));
        queue.submit(A, () -> written.add("a2"));
        assertEquals(1, tasks.size());
        tasks.poll().run();
        assertEquals(List.of("a2", "b1"), written);
        assertEquals(0, queue.size());
    }

    @Test
    void readersOnlyWaitForTheirRows() {
        queue.submit(A, () -> written.add("a"));
        queue.submit(PLAYER, () -> written.add("player"));
        queue.settle(PLAYER::equals);
        assertEquals(List.of("player"), written);
        tasks.poll().run();
        assertEquals(List.of("player", "a"), written);
    }

    @Test
    void readersWaitForARunningWrite() throws Exception {
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            WriteQueue threaded = new WriteQueue(executor, 0, errors::add);
            CountDownLatch started = new CountDownLatch(1), go = new CountDownLatch(1);
            threaded.submit(A, () -> {
                started.countDown();
                try {
                    go.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                written.add("first");
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            threaded.submit(A, () -> written.add("second"));
            Thread reader = Thread.ofPlatform().start(() -> threaded.settle(A::equals));
            reader.join(100);
            assertTrue(reader.isAlive());
            go.countDown();
            reader.join(5000);
            assertEquals(List.of("first", "second"), written);
        }
    }

    @Test
    void closingWritesTheRest() {
        for (int i = 0; i < 100; i++) {
            int id = i;
            queue.submit(new Key("t", i), () -> written.add("" + id));
        }
        queue.close(5000);
        assertEquals(100, written.size());
        queue.submit(A, () -> written.add("late"));
        assertEquals(100, written.size());
        assertEquals(1, errors.size());
        tasks.poll().run();
        assertEquals(100, written.size());
    }

    @Test
    void failedWritesAreTriedAgainButNotForever() throws Exception {
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            WriteQueue threaded = new WriteQueue(executor, 1, errors::add);
            AtomicInteger calls = new AtomicInteger();
            CountDownLatch done = new CountDownLatch(1);
            threaded.submit(A, () -> {
                calls.incrementAndGet();
                throw new IllegalStateException("broken");
            });
            threaded.submit(B, () -> {
                if (written.isEmpty()) {
                    written.add("failed once");
                    throw new IllegalStateException("gone for a moment");
                }
                written.add("b");
                done.countDown();
            });
            assertTrue(done.await(5, TimeUnit.SECONDS));
            for (int i = 0; i < 500 && threaded.size() > 0; i++) {
                Thread.sleep(10);
            }
            assertEquals(0, threaded.size());
            assertEquals(WriteQueue.ATTEMPTS, calls.get());
            assertEquals(List.of("failed once", "b"), written);
        }
    }

    @Test
    void aFailedWriteDoesNotReplaceANewerState() {
        queue.submit(A, () -> {
            queue.submit(A, () -> written.add("newer"));
            throw new IllegalStateException("broken");
        });
        queue.settle(A::equals);
        queue.settle(A::equals);
        assertEquals(List.of("newer"), written);
    }
}
