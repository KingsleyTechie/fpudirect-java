/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Clement Barisua Ndeekor and Nnaemeka Kingsley Ugwumba
 */
package io.github.kingsleytechie.fpudirect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Arrays;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FpuTest {

    @BeforeEach
    void requirePlatform() {
        assumeTrue(Fpu.isSupported(), "requires Linux on x86-64");
        Fpu.setRoundingMode(RoundingMode.NEAREST);
        Fpu.clearFlags();
    }

    @Test
    @DisplayName("machine-code SSE2 sum equals a plain Java loop bit for bit")
    void sseSumMatchesJavaLoop() {
        double[] a = new double[100_000];
        for (int i = 0; i < a.length; i++) {
            a[i] = Math.sin(i) * 1e3;
        }
        double loop = 0;
        for (double x : a) {
            loop += x;
        }
        assertEquals(loop, Fpu.sseSum(a));
    }

    @Test
    @DisplayName("x87 sum of 1e6 x 0.1 is far closer to the exact sum than the naive double sum")
    void x87SumIsMoreAccurate() {
        double[] a = new double[1_000_000];
        Arrays.fill(a, 0.1);
        BigDecimal exact = new BigDecimal(0.1).multiply(BigDecimal.valueOf(a.length));
        double naive = Fpu.sseSum(a);
        double ext = Fpu.x87Sum(a);
        double errNaive = new BigDecimal(naive).subtract(exact).abs().doubleValue();
        double errExt = new BigDecimal(ext).subtract(exact).abs().doubleValue();
        assertTrue(errExt * 500 < errNaive, () -> "x87 error " + errExt + " vs naive " + errNaive);
    }

    @Test
    void x87SumOfEmptyArrayIsZero() {
        assertEquals(0.0, Fpu.x87Sum(new double[0]));
    }

    @Test
    void x87VarianceMatchesExactValueForWellConditionedData() {
        double[] a = {2, 4, 4, 4, 5, 5, 7, 9};
        assertEquals(32.0 / 7.0, Fpu.x87Variance(a), 1e-15);
        assertThrows(IllegalArgumentException.class, () -> Fpu.x87Variance(new double[] {1}));
    }

    @Test
    @DisplayName("directed rounding brackets 1/3 and is restored by the scope")
    void roundingModeChangesDivision() {
        double down;
        double up;
        try (var _ = Fpu.withRoundingMode(RoundingMode.DOWN)) {
            down = Fpu.div(1.0, 3.0);
            assertEquals(RoundingMode.DOWN, Fpu.roundingMode());
        }
        try (var _ = Fpu.withRoundingMode(RoundingMode.UP)) {
            up = Fpu.div(1.0, 3.0);
        }
        assertEquals(RoundingMode.NEAREST, Fpu.roundingMode());
        assertEquals(Math.nextUp(down), up);
        BigDecimal third = BigDecimal.ONE.divide(BigDecimal.valueOf(3), new MathContext(60));
        assertTrue(new BigDecimal(down).compareTo(third) < 0);
        assertTrue(new BigDecimal(up).compareTo(third) > 0);
    }

    @Test
    void towardZeroTruncates() {
        double pos;
        double neg;
        double down;
        double up;
        try (var _ = Fpu.withRoundingMode(RoundingMode.TOWARD_ZERO)) {
            pos = Fpu.div(1.0, 3.0);
            neg = Fpu.div(-1.0, 3.0);
        }
        try (var _ = Fpu.withRoundingMode(RoundingMode.DOWN)) {
            down = Fpu.div(1.0, 3.0);
        }
        try (var _ = Fpu.withRoundingMode(RoundingMode.UP)) {
            up = Fpu.div(-1.0, 3.0);
        }
        assertEquals(down, pos);   // positive results truncate downward
        assertEquals(up, neg);     // negative results truncate upward
        assertEquals(-pos, neg);
    }

    @Test
    void sqrtIsCorrectlyRoundedInEveryMode() {
        double lo;
        double hi;
        try (var _ = Fpu.withRoundingMode(RoundingMode.DOWN)) {
            lo = Fpu.sqrt(2.0);
        }
        try (var _ = Fpu.withRoundingMode(RoundingMode.UP)) {
            hi = Fpu.sqrt(2.0);
        }
        assertEquals(Math.nextUp(lo), hi);
        assertTrue(lo == Math.sqrt(2.0) || hi == Math.sqrt(2.0));
    }

    @Test
    @DisplayName("Java arithmetic is silent, the hardware flags are not")
    void flagsRecordSilentJavaFaults() {
        double zero = Double.parseDouble("0");      // defeat javac constant folding
        double big = Double.parseDouble("1e200");

        Fpu.clearFlags();
        double inf = 1.7 / zero;
        assertTrue(Double.isInfinite(inf));
        assertTrue(Fpu.sseFlags().contains(FpuFlag.DIVIDE_BY_ZERO));

        Fpu.clearFlags();
        double nan = zero / zero;
        assertTrue(Double.isNaN(nan));
        assertTrue(Fpu.flags().contains(FpuFlag.INVALID));

        Fpu.clearFlags();
        double over = big * big;
        assertTrue(Double.isInfinite(over));
        assertTrue(Fpu.flags().contains(FpuFlag.OVERFLOW));
        assertTrue(Fpu.errorRaised());

        Fpu.clearFlags();
        assertFalse(Fpu.errorRaised());
    }

    @Test
    void x87FlagsAreSeparateFromSseFlags() {
        Fpu.clearFlags();
        double r = Fpu.x87Sqrt(-4.0);
        assertTrue(Double.isNaN(r));
        assertTrue(Fpu.x87Flags().contains(FpuFlag.INVALID));
        assertFalse(Fpu.sseFlags().contains(FpuFlag.INVALID));
        Fpu.clearFlags();
        assertEquals(Set.of(), Fpu.x87Flags());
    }

    @Test
    void reservedMxcsrBitsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> Fpu.setMxcsr(0x10000));
    }

    @Test
    @DisplayName("FSIN is badly wrong near pi; Math.sin is not")
    void hardwareSineIsInaccurateNearPi() {
        double libm = Math.sin(Math.PI);           // 1.2246467991473532e-16
        double hw = Fpu.x87Sin(Math.PI);
        assertNotEquals(libm, hw);
        assertTrue(Math.abs(hw - libm) / Math.ulp(libm) > 1e9);
    }

    @Test
    void newThreadsStartInRoundToNearest() throws InterruptedException {
        RoundingMode[] seen = new RoundingMode[1];
        try (var _ = Fpu.withRoundingMode(RoundingMode.UP)) {
            Thread t = new Thread(() -> seen[0] = Fpu.roundingMode());
            t.start();
            t.join();
        }
        assertEquals(RoundingMode.NEAREST, seen[0]);
    }

    @Test
    @SuppressWarnings("try")
    void scopeCannotBeClosedByAnotherThread() throws InterruptedException {
        RuntimeException[] err = new RuntimeException[1];
        try (var s = Fpu.withRoundingMode(RoundingMode.UP)) {
            Thread t = new Thread(() -> {
                try {
                    s.close();
                } catch (RuntimeException e) {
                    err[0] = e;
                }
            });
            t.start();
            t.join();
        }
        assertTrue(err[0] instanceof IllegalStateException);
    }
}
