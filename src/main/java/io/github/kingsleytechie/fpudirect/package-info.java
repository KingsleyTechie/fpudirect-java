/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Clement Barisua Ndeekor and Nnaemeka Kingsley Ugwumba
 */

/**
 * Direct access to the x86-64 floating point hardware from Java.
 *
 * <p>The Java language fixes the rounding mode to round-to-nearest, gives no
 * access to the IEEE 754 exception flags and never uses the 80-bit x87
 * registers. This package reaches those features by executing a small set of
 * hand-written, reviewed machine-code routines through the Foreign Function and
 * Memory API (JEP 454). No JNI code and no C compiler are involved.
 *
 * <h2>Entry points</h2>
 * <ul>
 *   <li>{@link io.github.kingsleytechie.fpudirect.Fpu}: flags, rounding mode,
 *       x87 extended-precision reductions and single opaque operations.</li>
 *   <li>{@link io.github.kingsleytechie.fpudirect.Interval}: interval arithmetic
 *       with guaranteed enclosures, safe under JIT compilation.</li>
 * </ul>
 *
 * <h2>Requirements</h2>
 * Java 22 or later, Linux on x86-64, and native access enabled for the caller
 * ({@code --enable-native-access=ALL-UNNAMED} or the module name).
 */
package io.github.kingsleytechie.fpudirect;
