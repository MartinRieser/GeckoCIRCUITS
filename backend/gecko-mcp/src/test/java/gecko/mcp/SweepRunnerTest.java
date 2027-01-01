package gecko.mcp;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Unit tests for {@link SweepRunner} parallelism defaults.
 */
class SweepRunnerTest {

    @Test
    void defaultMaxParallelScalesWithHostCpuCountAndClamps() {
        assertEquals(2, SweepRunner.defaultMaxParallel(1));
        assertEquals(2, SweepRunner.defaultMaxParallel(2));
        assertEquals(2, SweepRunner.defaultMaxParallel(4));
        assertEquals(4, SweepRunner.defaultMaxParallel(8));
        assertEquals(6, SweepRunner.defaultMaxParallel(12));
        assertEquals(8, SweepRunner.defaultMaxParallel(16));
        assertEquals(8, SweepRunner.defaultMaxParallel(32));
        assertEquals(8, SweepRunner.defaultMaxParallel(64));
    }
}
