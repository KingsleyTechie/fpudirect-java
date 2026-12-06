/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Clement Barisua Ndeekor and Nnaemeka Kingsley Ugwumba
 */
package io.github.kingsleytechie.fpudirect;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Direct access to the floating point unit of an x86-64 processor.
 *
 * <h2>What this class provides</h2>
 * <ul>
 *   <li><b>Exception flags.</b> {@link #clearFlags()} and {@link #flags()} expose
 *       the sticky IEEE 754 flags that Java arithmetic sets silently, so a batch
 *       of ordinary Java code can be checked for overflow, division by zero or
 *       invalid operations with two calls.</li>
 *   <li><b>Rounding control.</b> {@link #withRoundingMode(RoundingMode)} changes
 *       the MXCSR rounding mode for the current thread. Combined with the opaque
 *       operations {@link #add}, {@link #sub}, {@link #mul}, {@link #div} and
 *       {@link #sqrt} (or with {@link Interval}) it yields guaranteed bounds.</li>
 *   <li><b>x87 extended precision.</b> {@link #x87Sum} and {@link #x87Variance}
 *       accumulate in 80-bit registers, reproducing the behaviour of legacy
 *       FORTRAN and C {@code long double} code.</li>
 * </ul>
 *
 * <h2>Rules for directed rounding</h2>
 * <ol>
 *   <li>The JIT compilers (C1, C2) assume round-to-nearest and may merge or
 *       move ordinary {@code +,-,*,/} across a rounding-mode change. Inside a
 *       directed-rounding region, perform every rounded operation through this
 *       class (or {@link Interval}); never with Java operators.</li>
 *   <li>Compile-time constant expressions are evaluated by {@code javac} under
 *       round-to-nearest and are not affected by the rounding mode.</li>
 *   <li>MXCSR is per thread. A newly started Java thread runs in round-to-nearest.</li>
 *   <li>Library functions such as {@link Math#exp} are not guaranteed to honour
 *       the mode; only the five basic operations are.</li>
 * </ol>
 *
 * <p>All methods are thread-safe in the sense that they only affect the
 * calling thread's floating point state.
 */
public final class Fpu {

    /**
     * Lazily bound routines. The handles are {@code static final} so that the
     * JIT treats them as constants and inlines the native call path.
     */
    private static final class K {
        static final KernelLibrary LIB = KernelLibrary.load();
        static final MethodHandle X87_SUM = LIB.handle("x87_sum");
        static final MethodHandle X87_VAR = LIB.handle("x87_var");
        static final MethodHandle SSE_SUM = LIB.scalar("sum");
        static final MethodHandle X87_FSIN = LIB.handle("x87_fsin");
        static final MethodHandle X87_FSQRT = LIB.handle("x87_fsqrt");
        static final MethodHandle ADD = LIB.scalar("add");
        static final MethodHandle SUB = LIB.scalar("sub");
        static final MethodHandle MUL = LIB.scalar("mul");
        static final MethodHandle DIV = LIB.scalar("div");
        static final MethodHandle SQRT = LIB.scalar("sqrt");
        static final MethodHandle GET_MXCSR = LIB.handle("get_mxcsr");
        static final MethodHandle SET_MXCSR = LIB.handle("set_mxcsr");
        static final MethodHandle X87_STATUS = LIB.handle("x87_status");
        static final MethodHandle X87_CLEAR = LIB.handle("x87_clear");
        static final MethodHandle NOP = LIB.handle("nop_ret");
    }

    private static final int FLAG_BITS = 0x3F;
    private static final int MXCSR_RESERVED = 0xFFFF0000;

    private Fpu() {
    }

    /** Returns true if FpuDirect can run on this platform (Linux, x86-64). */
    public static boolean isSupported() {
        if (!KernelLibrary.platformSupported()) {
            return false;
        }
        try {
            Objects.requireNonNull(K.LIB);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ flags

    /** Clears the six exception flags of both MXCSR and the x87 status word. */
    public static void clearFlags() {
        setMxcsr(mxcsr() & ~FLAG_BITS);
        try {
            K.X87_CLEAR.invokeExact();
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** Flags raised by SSE arithmetic (all Java {@code double} and {@code float} operations). */
    public static Set<FpuFlag> sseFlags() {
        return FpuFlag.decode(mxcsr() & FLAG_BITS);
    }

    /** Flags raised by x87 arithmetic (the {@code x87*} methods of this class). */
    public static Set<FpuFlag> x87Flags() {
        return FpuFlag.decode(x87StatusWord() & FLAG_BITS);
    }

    /** Union of {@link #sseFlags()} and {@link #x87Flags()}. */
    public static Set<FpuFlag> flags() {
        EnumSet<FpuFlag> all = EnumSet.noneOf(FpuFlag.class);
        all.addAll(sseFlags());
        all.addAll(x87Flags());
        return all;
    }

    /** True if any of {@link FpuFlag#ERRORS} has been raised since the last {@link #clearFlags()}. */
    public static boolean errorRaised() {
        Set<FpuFlag> f = flags();
        f.retainAll(FpuFlag.ERRORS);
        return !f.isEmpty();
    }

    // ---------------------------------------------------------- rounding mode

    /** The rounding mode currently in force for this thread. */
    public static RoundingMode roundingMode() {
        return RoundingMode.fromMxcsr(mxcsr());
    }

    /** Sets the rounding mode for this thread. Prefer {@link #withRoundingMode(RoundingMode)}. */
    public static void setRoundingMode(RoundingMode mode) {
        Objects.requireNonNull(mode, "mode");
        setMxcsr((mxcsr() & ~RoundingMode.MASK) | mode.mxcsrBits());
    }

    /**
     * Sets the rounding mode until the returned scope is closed.
     * <pre>{@code
     * try (var up = Fpu.withRoundingMode(RoundingMode.UP)) {
     *     upper = Fpu.div(a, b);
     * }
     * }</pre>
     */
    public static RoundingScope withRoundingMode(RoundingMode mode) {
        return new RoundingScope(Objects.requireNonNull(mode, "mode"));
    }

    // ------------------------------------------------------ opaque operations

    /** {@code a + b}, rounded in the current mode; never folded or moved by the JIT. */
    public static double add(double a, double b) {
        try {
            return (double) K.ADD.invokeExact(a, b);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** {@code a - b}, rounded in the current mode; never folded or moved by the JIT. */
    public static double sub(double a, double b) {
        try {
            return (double) K.SUB.invokeExact(a, b);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** {@code a * b}, rounded in the current mode; never folded or moved by the JIT. */
    public static double mul(double a, double b) {
        try {
            return (double) K.MUL.invokeExact(a, b);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** {@code a / b}, rounded in the current mode; never folded or moved by the JIT. */
    public static double div(double a, double b) {
        try {
            return (double) K.DIV.invokeExact(a, b);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** Square root (SQRTSD / VSQRTSD), correctly rounded in the current mode. */
    public static double sqrt(double x) {
        try {
            return (double) K.SQRT.invokeExact(x);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    // ------------------------------------------------------------- x87 routines

    /** Sum accumulated in an 80-bit x87 register and rounded once. */
    public static double x87Sum(double[] values) {
        Objects.requireNonNull(values, "values");
        try (Arena arena = Arena.ofConfined()) {
            return x87Sum(copy(arena, values));
        }
    }

    /** Sum of the doubles in a native segment, accumulated in an 80-bit register. */
    public static double x87Sum(MemorySegment values) {
        try {
            return (double) K.X87_SUM.invokeExact(values, count(values));
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** Naive binary64 sum in machine code (SSE2, or AVX where available). Reference for {@link #x87Sum}. */
    public static double sseSum(double[] values) {
        Objects.requireNonNull(values, "values");
        try (Arena arena = Arena.ofConfined()) {
            return sseSum(copy(arena, values));
        }
    }

    /** Naive binary64 sum of a native segment. */
    public static double sseSum(MemorySegment values) {
        try {
            return (double) K.SSE_SUM.invokeExact(values, count(values));
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /**
     * One-pass sample variance with 80-bit accumulators. Intended for
     * reproducing legacy results; for new code a two-pass or Welford algorithm
     * in plain Java is more accurate.
     *
     * @throws IllegalArgumentException if fewer than two values are given
     */
    public static double x87Variance(double[] values) {
        Objects.requireNonNull(values, "values");
        try (Arena arena = Arena.ofConfined()) {
            return x87Variance(copy(arena, values));
        }
    }

    /** One-pass sample variance of a native segment with 80-bit accumulators. */
    public static double x87Variance(MemorySegment values) {
        long n = count(values);
        if (n < 2) {
            throw new IllegalArgumentException("variance needs at least two values");
        }
        try {
            return (double) K.X87_VAR.invokeExact(values, n);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /**
     * Hardware FSIN. <b>Not accurate</b> near multiples of pi (errors above
     * 10<sup>14</sup> ulp); provided for study and reproduction only.
     */
    public static double x87Sin(double x) {
        try {
            return (double) K.X87_FSIN.invokeExact(x);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** Hardware FSQRT followed by rounding to double (double rounding; about 2.4e-4 of results differ from {@link Math#sqrt}). */
    public static double x87Sqrt(double x) {
        try {
            return (double) K.X87_FSQRT.invokeExact(x);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    // ---------------------------------------------------------- raw registers

    /** Raw value of the MXCSR register of the current thread. */
    public static int mxcsr() {
        try {
            return (int) K.GET_MXCSR.invokeExact();
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /**
     * Writes MXCSR. Bits 16 to 31 are reserved and must be zero.
     *
     * @throws IllegalArgumentException if a reserved bit is set (the processor would fault)
     */
    public static void setMxcsr(int value) {
        if ((value & MXCSR_RESERVED) != 0) {
            throw new IllegalArgumentException("reserved MXCSR bits set: 0x" + Integer.toHexString(value));
        }
        try {
            K.SET_MXCSR.invokeExact(value);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** Raw value of the x87 status word. */
    public static int x87StatusWord() {
        try {
            return (int) K.X87_STATUS.invokeExact();
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** True if the VEX-encoded (AVX) variants of the scalar routines are in use. */
    public static boolean usesAvx() {
        return K.LIB.avx();
    }

    /** Calls an empty routine; useful only to measure the native call path. */
    public static double nop(double x) {
        try {
            return (double) K.NOP.invokeExact(x);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    // ---------------------------------------------------------------- helpers

    private static MemorySegment copy(Arena arena, double[] values) {
        MemorySegment s = arena.allocate(ValueLayout.JAVA_DOUBLE, Math.max(values.length, 1));
        MemorySegment.copy(values, 0, s, ValueLayout.JAVA_DOUBLE, 0, values.length);
        return s.asSlice(0, (long) values.length * Double.BYTES);
    }

    private static long count(MemorySegment s) {
        Objects.requireNonNull(s, "values");
        if (!s.isNative()) {
            throw new IllegalArgumentException("segment must be native (off-heap)");
        }
        if (s.byteSize() % Double.BYTES != 0) {
            throw new IllegalArgumentException("segment size is not a multiple of 8 bytes");
        }
        return s.byteSize() / Double.BYTES;
    }

    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException r) {
            return r;
        }
        if (t instanceof Error e) {
            throw e;
        }
        return new IllegalStateException(t);
    }
}
