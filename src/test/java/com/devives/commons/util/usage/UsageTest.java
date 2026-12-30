/**
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.devives.commons.util.usage;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link Usage}, focusing on the {@code borrowed(T)} and {@code owned(T)} factories.
 */
class UsageTest {

    @Test
    void borrowedShouldRejectNullInstance() {
        assertThrows(NullPointerException.class, () -> Usage.<String>borrowed(null));
    }

    @Test
    void ownedShouldRejectNullInstance() {
        assertThrows(NullPointerException.class, () -> Usage.<RecordingCloseable>owned(null));
    }

    @Test
    void borrowedShouldExposeInstanceAndStartNotClosed() {
        final RecordingCloseable instance = new RecordingCloseable(0);
        final Usage<RecordingCloseable> usage = Usage.borrowed(instance);

        assertNotNull(usage);
        assertSame(instance, usage.get());
        assertFalse(usage.isClosed(), "A freshly created usage is expected to be open.");
    }

    @Test
    void borrowedCloseShouldCloseHandleOnly() throws Exception {
        final RecordingCloseable instance = new RecordingCloseable(0);
        final Usage<RecordingCloseable> usage = Usage.borrowed(instance);

        usage.close();

        assertTrue(usage.isClosed(), "Borrowed usage is expected to be closed after close().");
        assertEquals(0, instance.getCloseCount(), "Borrowed object is expected not to be closed by the usage.");
    }

    @Test
    void borrowedCloseShouldBeIdempotent() {
        final RecordingCloseable instance = new RecordingCloseable(0);
        final Usage<RecordingCloseable> usage = Usage.borrowed(instance);

        assertDoesNotThrow(usage::close);
        assertDoesNotThrow(usage::close);

        assertTrue(usage.isClosed());
        assertEquals(0, instance.getCloseCount(), "Borrowed object is expected not to be closed by the usage.");
    }

    @Test
    void ownedShouldExposeInstanceAndStartNotClosed() {
        final RecordingCloseable instance = new RecordingCloseable(0);
        final Usage<RecordingCloseable> usage = Usage.owned(instance);

        assertNotNull(usage);
        assertSame(instance, usage.get());
        assertFalse(usage.isClosed(), "A freshly created usage is expected to be open.");
    }

    @Test
    void ownedCloseShouldCloseInstance() throws Exception {
        final RecordingCloseable instance = new RecordingCloseable(0);
        final Usage<RecordingCloseable> usage = Usage.owned(instance);

        usage.close();

        assertTrue(usage.isClosed(), "Owned usage is expected to be closed after close().");
        assertEquals(1, instance.getCloseCount(), "Owned object is expected to be closed exactly once.");
    }

    @Test
    void ownedRepeatedCloseShouldBeIgnored() throws Exception {
        final RecordingCloseable instance = new RecordingCloseable(0);
        final Usage<RecordingCloseable> usage = Usage.owned(instance);

        usage.close();
        assertDoesNotThrow(usage::close);
        assertDoesNotThrow(usage::close);

        assertTrue(usage.isClosed());
        assertEquals(1, instance.getCloseCount(), "Owned object is expected to be closed exactly once.");
    }

    @Test
    void ownedShouldBeClosedByTryWithResources() throws Exception {
        final RecordingCloseable instance = new RecordingCloseable(0);

        try (Usage<RecordingCloseable> usage = Usage.owned(instance)) {
            assertSame(instance, usage.get());
            assertFalse(usage.isClosed());
        }

        assertEquals(1, instance.getCloseCount(), "Owned object is expected to be closed by try-with-resources.");
    }

    @Test
    void ownedCloseFailureShouldPropagateAndAllowRetry() throws Exception {
        final RecordingCloseable instance = new RecordingCloseable(1);
        final Usage<RecordingCloseable> usage = Usage.owned(instance);

        final IOException thrown = assertThrows(IOException.class, usage::close,
                "The failure of the owned object is expected to be reported to the caller.");
        assertSame(instance.getLastFailure(), thrown,
                "The exact exception thrown while closing the owned object is expected to be propagated as is.");
        assertFalse(usage.isClosed(), "Usage is expected to stay open after a failed close.");
        assertEquals(0, instance.getCloseCount(), "Failed close is not expected to release the owned object.");

        usage.close();

        assertTrue(usage.isClosed(), "Retry of close is expected to succeed and to close the usage.");
        assertEquals(1, instance.getCloseCount(), "Owned object is expected to be closed exactly once.");
    }

    @Test
    void ownedRepeatedCloseFailureShouldPropagateAndKeepUsageOpen() {
        final RecordingCloseable instance = new RecordingCloseable(2);
        final Usage<RecordingCloseable> usage = Usage.owned(instance);

        assertThrows(IOException.class, usage::close);
        assertFalse(usage.isClosed());

        assertThrows(IOException.class, usage::close);
        assertFalse(usage.isClosed(), "Usage is expected to stay open while close keeps failing.");

        assertDoesNotThrow(usage::close);
        assertTrue(usage.isClosed());
        assertEquals(1, instance.getCloseCount());
    }

    /**
     * An {@link AutoCloseable} recording how many times it has been closed and able to fail closing.
     */
    private static final class RecordingCloseable implements AutoCloseable {
        private final AtomicInteger remainingFailures;
        private final AtomicInteger closeCount = new AtomicInteger();
        private IOException lastFailure;

        private RecordingCloseable(final int remainingFailures) {
            this.remainingFailures = new AtomicInteger(remainingFailures);
        }

        @Override
        public void close() throws Exception {
            if (this.remainingFailures.getAndDecrement() > 0) {
                this.lastFailure = new IOException("Simulated close failure.");
                throw this.lastFailure;
            }
            this.closeCount.incrementAndGet();
        }

        private int getCloseCount() {
            return this.closeCount.get();
        }

        /**
         * @return the exact exception instance thrown by the most recent failing {@link #close()}, otherwise {@code null}.
         */
        private IOException getLastFailure() {
            return this.lastFailure;
        }
    }
}
