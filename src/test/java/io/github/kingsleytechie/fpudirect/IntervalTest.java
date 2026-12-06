/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Clement Barisua Ndeekor and Nnaemeka Kingsley Ugwumba
 */
package io.github.kingsleytechie.fpudirect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Random;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class IntervalTest {

    private static final MathContext MC = new MathContext(80);

    @BeforeEach
    void requirePlatform() {
        assumeTrue(Fpu.isSupported(), "requires Linux on x86-64");
    }

    private static boolean encloses(Interval i, BigDecimal exact) {
        return new BigDecimal(i.lo()).compareTo(exact) <= 0 && exact.compareTo(new BigDecimal(i.hi())) <= 0;
    }

    @Test
    @DisplayName("+, -, *, / of random point intervals always enclose the exact result")
    void basicOperationsEncloseExactResults() {
        Random r = new Random(1);
        for (int k = 0; k < 20_000; k++) {
            double a = (r.nextDouble() - 0.5) * Math.pow(10, r.nextInt(12) - 6);
            double b = (r.nextDouble() - 0.5) * Math.pow(10, r.nextInt(12) - 6);
            if (b == 0) {
                continue;
            }
            Interval x = Interval.point(a);
            Interval y = Interval.point(b);
            BigDecimal A = new BigDecimal(a);
            BigDecimal B = new BigDecimal(b);
            assertTrue(encloses(x.add(y), A.add(B)));
            assertTrue(encloses(x.sub(y), A.subtract(B)));
            assertTrue(encloses(x.mul(y), A.multiply(B)));
            assertTrue(encloses(x.div(y), A.divide(B, MC)));
        }
    }

    @Test
    void sqrtEnclosesExactRoot() {
        Random r = new Random(2);
        for (int k = 0; k < 5_000; k++) {
            double a = r.nextDouble() * 1e6;
            Interval s = Interval.point(a).sqrt();
            BigDecimal exact = new BigDecimal(a).sqrt(MC);
            assertTrue(encloses(s, exact));
            assertTrue(s.hi() == s.lo() || Math.nextUp(s.lo()) == s.hi());
        }
    }

    @Test
    @DisplayName("Cockcroft-Gault enclosures stay valid after C2 compilation")
    void enclosuresSurviveJitCompilation() {
        Random r = new Random(7);
        int checked = 0;
        for (int i = 0; i < 200_000; i++) {
            double age = 18 + r.nextInt(77);
            double wt = Math.round((72 + 15 * r.nextGaussian()) * 10) / 10.0;
            double scr = Math.round(Math.exp(0.35 * r.nextGaussian()) * 100) / 100.0;
            if (wt < 35 || scr < 0.3) {
                continue;
            }
            Interval crcl = Interval.point(140).sub(age).mul(wt).div(Interval.point(72).mul(scr));
            if (i % 100 == 0) {
                BigDecimal exact = new BigDecimal(140 - age).multiply(new BigDecimal(wt))
                        .divide(new BigDecimal(72.0).multiply(new BigDecimal(scr)), MC);
                assertTrue(encloses(crcl, exact), () -> "lost enclosure: " + crcl);
                checked++;
            }
        }
        assertTrue(checked > 1_000);
    }

    @Test
    void decimalLiteralsAreEnclosed() {
        Interval tenth = Interval.of("0.1");
        assertTrue(encloses(tenth, new BigDecimal("0.1")));
        assertEquals(Math.nextUp(tenth.lo()), tenth.hi());
        assertEquals(Interval.point(0.5), Interval.of("0.5"));
    }

    @Test
    void widenedOperandsGiveWiderResults() {
        Interval x = new Interval(1, 2);
        Interval y = new Interval(-3, 4);
        assertEquals(new Interval(-6, 8), x.mul(y));
        assertEquals(new Interval(-2, 6), x.add(y));
        assertEquals(new Interval(-3, 5), x.sub(y));
    }

    @Test
    void invalidOperationsAreRejected() {
        assertThrows(ArithmeticException.class, () -> Interval.point(1).div(new Interval(-1, 1)));
        assertThrows(ArithmeticException.class, () -> new Interval(-1, 4).sqrt());
        assertThrows(IllegalArgumentException.class, () -> new Interval(2, 1));
        assertThrows(IllegalArgumentException.class, () -> Interval.point(Double.NaN));
    }

    @Test
    void operationsRestoreTheCallersRoundingMode() {
        try (var _ = Fpu.withRoundingMode(RoundingMode.TOWARD_ZERO)) {
            Interval.point(1).div(3);
            assertEquals(RoundingMode.TOWARD_ZERO, Fpu.roundingMode());
        }
    }
}
