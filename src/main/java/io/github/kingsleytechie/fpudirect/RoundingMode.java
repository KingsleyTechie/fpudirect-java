/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Clement Barisua Ndeekor and Nnaemeka Kingsley Ugwumba
 */
package io.github.kingsleytechie.fpudirect;

/**
 * The four IEEE 754 rounding-direction attributes, as encoded in the RC field
 * (bits 13 and 14) of the SSE {@code MXCSR} register.
 *
 * <p>Java arithmetic is specified to round to nearest ({@link #NEAREST}). The
 * other modes only affect operations executed while they are in force, and
 * only operations that actually reach the hardware at run time; see
 * {@link Fpu#withRoundingMode(RoundingMode)} for the caveats.
 */
public enum RoundingMode {
    /** Round to nearest, ties to even. The IEEE 754 and Java default. */
    NEAREST(0),
    /** Round toward negative infinity. */
    DOWN(1),
    /** Round toward positive infinity. */
    UP(2),
    /** Round toward zero (truncate). */
    TOWARD_ZERO(3);

    static final int SHIFT = 13;
    static final int MASK = 0b11 << SHIFT;

    private final int bits;

    RoundingMode(int bits) {
        this.bits = bits;
    }

    /** Returns this mode positioned in an MXCSR value. */
    int mxcsrBits() {
        return bits << SHIFT;
    }

    /** Decodes the RC field of an MXCSR value. */
    static RoundingMode fromMxcsr(int mxcsr) {
        return values()[(mxcsr & MASK) >>> SHIFT];
    }
}
