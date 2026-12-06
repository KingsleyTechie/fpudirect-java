/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Clement Barisua Ndeekor and Nnaemeka Kingsley Ugwumba
 */
package io.github.kingsleytechie.fpudirect;

import java.util.EnumSet;
import java.util.Set;

/**
 * IEEE 754 exception flags as recorded by the x86 hardware.
 *
 * <p>The flags are <em>sticky</em>: once an operation raises one it stays set
 * until software clears it. Both the SSE unit (bits 0 to 5 of {@code MXCSR})
 * and the x87 unit (bits 0 to 5 of its status word) use the same bit layout.
 */
public enum FpuFlag {
    /** Invalid operation, e.g. {@code 0/0}, {@code sqrt(-1)}, {@code inf - inf}. Result is NaN. */
    INVALID,
    /** An operand was denormal (subnormal). x86 specific, not an IEEE 754 flag. */
    DENORMAL,
    /** Division of a finite non-zero number by zero. Result is an infinity. */
    DIVIDE_BY_ZERO,
    /** The rounded result was too large to represent. Result is an infinity or the largest finite value. */
    OVERFLOW,
    /** The result was tiny and inexact. Result is subnormal or zero. */
    UNDERFLOW,
    /** The result was rounded. Raised by most arithmetic; usually not an error. */
    INEXACT;

    /** The flags that usually indicate a defect in the data or the computation. */
    public static final Set<FpuFlag> ERRORS = java.util.Collections.unmodifiableSet(EnumSet.of(INVALID, DIVIDE_BY_ZERO, OVERFLOW));

    /** Decodes the six low bits of an MXCSR value or x87 status word. */
    static EnumSet<FpuFlag> decode(int bits) {
        EnumSet<FpuFlag> set = EnumSet.noneOf(FpuFlag.class);
        for (FpuFlag f : values()) {
            if ((bits & (1 << f.ordinal())) != 0) {
                set.add(f);
            }
        }
        return set;
    }
}
