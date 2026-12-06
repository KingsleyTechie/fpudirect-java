/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Clement Barisua Ndeekor and Nnaemeka Kingsley Ugwumba
 */
package io.github.kingsleytechie.fpudirect;

/**
 * A closed interval {@code [lo, hi]} of doubles with outward-rounded
 * arithmetic: the result of every operation is guaranteed to contain the exact
 * real result for all real arguments inside the operand intervals.
 *
 * <p>Lower bounds are computed with the hardware rounding toward negative
 * infinity and upper bounds toward positive infinity, using the opaque
 * operations of {@link Fpu}. Because each rounded operation is a native call,
 * the guarantee holds in the interpreter and after C1 or C2 compilation alike.
 *
 * <p>Endpoints must be finite. Operations that would need an unbounded result
 * (division by an interval containing zero, square root of a negative
 * interval) throw.
 *
 * <pre>{@code
 * // Cockcroft-Gault creatinine clearance with a guaranteed enclosure
 * Interval crcl = Interval.point(140).sub(age).mul(weight)
 *         .div(Interval.point(72).mul(creatinine));
 * }</pre>
 *
 * @param lo lower bound
 * @param hi upper bound
 */
public record Interval(double lo, double hi) {

    /**
     * Creates an interval.
     *
     * @throws IllegalArgumentException if an endpoint is not finite or {@code lo > hi}
     */
    public Interval {
        if (!Double.isFinite(lo) || !Double.isFinite(hi)) {
            throw new IllegalArgumentException("interval endpoints must be finite: [" + lo + ", " + hi + "]");
        }
        if (lo > hi) {
            throw new IllegalArgumentException("lo > hi: [" + lo + ", " + hi + "]");
        }
    }

    /** The degenerate interval {@code [x, x]}. Exact for any double {@code x}. */
    public static Interval point(double x) {
        return new Interval(x, x);
    }

    /**
     * The narrowest interval that contains the decimal number written in
     * {@code text}, e.g. {@code "0.1"}, which no double represents exactly.
     */
    public static Interval of(String text) {
        java.math.BigDecimal v = new java.math.BigDecimal(text);
        double d = v.doubleValue();
        int c = new java.math.BigDecimal(d).compareTo(v);
        if (c == 0) {
            return point(d);
        }
        return c < 0 ? new Interval(d, Math.nextUp(d)) : new Interval(Math.nextDown(d), d);
    }

    /** True if {@code x} lies in this interval. */
    public boolean contains(double x) {
        return lo <= x && x <= hi;
    }

    /** Upper minus lower bound, rounded up. */
    public double width() {
        RoundingMode saved = Fpu.roundingMode();
        try {
            Fpu.setRoundingMode(RoundingMode.UP);
            return Fpu.sub(hi, lo);
        } finally {
            Fpu.setRoundingMode(saved);
        }
    }

    /** Midpoint, rounded to nearest; lies inside the interval. */
    public double mid() {
        return lo + (hi - lo) / 2;
    }

    /** Interval sum {@code [lo + o.lo, hi + o.hi]}, rounded outward. */
    public Interval add(Interval o) {
        RoundingMode saved = Fpu.roundingMode();
        try {
            Fpu.setRoundingMode(RoundingMode.DOWN);
            double l = Fpu.add(lo, o.lo);
            Fpu.setRoundingMode(RoundingMode.UP);
            double h = Fpu.add(hi, o.hi);
            return new Interval(l, h);
        } finally {
            Fpu.setRoundingMode(saved);
        }
    }

    /** Adds the exact double {@code x}. */
    public Interval add(double x) {
        return add(point(x));
    }

    /** Interval difference {@code [lo - o.hi, hi - o.lo]}, rounded outward. */
    public Interval sub(Interval o) {
        RoundingMode saved = Fpu.roundingMode();
        try {
            Fpu.setRoundingMode(RoundingMode.DOWN);
            double l = Fpu.sub(lo, o.hi);
            Fpu.setRoundingMode(RoundingMode.UP);
            double h = Fpu.sub(hi, o.lo);
            return new Interval(l, h);
        } finally {
            Fpu.setRoundingMode(saved);
        }
    }

    /** Subtracts the exact double {@code x}. */
    public Interval sub(double x) {
        return sub(point(x));
    }

    /** Interval product: the hull of the four endpoint products, rounded outward. */
    public Interval mul(Interval o) {
        RoundingMode saved = Fpu.roundingMode();
        try {
            Fpu.setRoundingMode(RoundingMode.DOWN);
            double l = min4(Fpu.mul(lo, o.lo), Fpu.mul(lo, o.hi), Fpu.mul(hi, o.lo), Fpu.mul(hi, o.hi));
            Fpu.setRoundingMode(RoundingMode.UP);
            double h = max4(Fpu.mul(lo, o.lo), Fpu.mul(lo, o.hi), Fpu.mul(hi, o.lo), Fpu.mul(hi, o.hi));
            return new Interval(l, h);
        } finally {
            Fpu.setRoundingMode(saved);
        }
    }

    /** Multiplies by the exact double {@code x}. */
    public Interval mul(double x) {
        return mul(point(x));
    }

    /**
     * Interval division.
     *
     * @throws ArithmeticException if the divisor contains zero
     */
    public Interval div(Interval o) {
        if (o.lo <= 0 && o.hi >= 0) {
            throw new ArithmeticException("divisor interval contains zero: " + o);
        }
        RoundingMode saved = Fpu.roundingMode();
        try {
            Fpu.setRoundingMode(RoundingMode.DOWN);
            double l = min4(Fpu.div(lo, o.lo), Fpu.div(lo, o.hi), Fpu.div(hi, o.lo), Fpu.div(hi, o.hi));
            Fpu.setRoundingMode(RoundingMode.UP);
            double h = max4(Fpu.div(lo, o.lo), Fpu.div(lo, o.hi), Fpu.div(hi, o.lo), Fpu.div(hi, o.hi));
            return new Interval(l, h);
        } finally {
            Fpu.setRoundingMode(saved);
        }
    }

    /** Divides by the exact double {@code x}; throws if {@code x} is zero. */
    public Interval div(double x) {
        return div(point(x));
    }

    /**
     * Interval square root.
     *
     * @throws ArithmeticException if the interval has a negative lower bound
     */
    public Interval sqrt() {
        if (lo < 0) {
            throw new ArithmeticException("square root of an interval with negative values: " + this);
        }
        RoundingMode saved = Fpu.roundingMode();
        try {
            Fpu.setRoundingMode(RoundingMode.DOWN);
            double l = Fpu.sqrt(lo);
            Fpu.setRoundingMode(RoundingMode.UP);
            double h = Fpu.sqrt(hi);
            return new Interval(l, h);
        } finally {
            Fpu.setRoundingMode(saved);
        }
    }

    private static double min4(double a, double b, double c, double d) {
        return Math.min(Math.min(a, b), Math.min(c, d));
    }

    private static double max4(double a, double b, double c, double d) {
        return Math.max(Math.max(a, b), Math.max(c, d));
    }

    @Override
    public String toString() {
        return "[" + lo + ", " + hi + "]";
    }
}
