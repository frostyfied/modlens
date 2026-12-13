package com.modlens.desktop;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class SingleInstanceTest {

    @Test
    void secondLaunchAsksTheFirstToShowItselfAndDoesNotStart(@TempDir Path dir) throws Exception {
        CountDownLatch shown = new CountDownLatch(1);
        try (SingleInstance first = SingleInstance.acquire(dir, shown::countDown)) {
            assertNotNull(first, "the first launch becomes the running copy");

            assertNull(SingleInstance.acquire(dir, () -> fail("the second launch must not become a running copy")));
            assertTrue(shown.await(5, TimeUnit.SECONDS), "the running copy is asked to show its window");
        }
    }

    @Test
    void aNewLaunchStartsNormallyOnceThePreviousCopyHasClosed(@TempDir Path dir) throws Exception {
        SingleInstance first = SingleInstance.acquire(dir, () -> { });
        assertNotNull(first);
        first.close();

        try (SingleInstance next = SingleInstance.acquire(dir, () -> { })) {
            assertNotNull(next);
        }
    }
}
