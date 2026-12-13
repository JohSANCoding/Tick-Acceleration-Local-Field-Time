package localfieldtime;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.management.ManagementFactory;

/** Test helper: measures bytes allocated by the current thread (HotSpot's com.sun.management extension). */
public final class AllocationProbe {
    private AllocationProbe() {
    }

    /**
     * Runs {@code body} {@code warmup} times, then {@code iterations} times while measuring, and asserts that fewer
     * than {@code limitBytes} were allocated in the measured part. Skips (assumption) when the JVM cannot measure.
     */
    public static void assertAllocatesLessThan(long limitBytes, int warmup, int iterations, Runnable body) {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        assumeTrue(bean instanceof com.sun.management.ThreadMXBean, "per-thread allocation not measurable");
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) bean;
        assumeTrue(mx.isThreadAllocatedMemorySupported() && mx.isThreadAllocatedMemoryEnabled(),
                "per-thread allocation not measurable");
        for (int i = 0; i < warmup; i++) {
            body.run();
        }
        long tid = Thread.currentThread().threadId();
        long before = mx.getThreadAllocatedBytes(tid);
        for (int i = 0; i < iterations; i++) {
            body.run();
        }
        long allocated = mx.getThreadAllocatedBytes(tid) - before;
        assertTrue(allocated < limitBytes, "allocated " + allocated + " bytes over " + iterations + " calls");
    }
}
