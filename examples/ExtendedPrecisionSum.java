/*
 * SPDX-License-Identifier: MIT
 *
 * Summing ten million 0.1 mL infusion increments four ways.
 *
 *   mvn -q compile
 *   java --enable-native-access=ALL-UNNAMED -cp target/classes examples/ExtendedPrecisionSum.java
 */
import io.github.kingsleytechie.fpudirect.Fpu;

import java.math.BigDecimal;
import java.util.Arrays;

public class ExtendedPrecisionSum {
    public static void main(String[] args) {
        double[] v = new double[10_000_000];
        Arrays.fill(v, 0.1);
        BigDecimal exact = new BigDecimal(0.1).multiply(BigDecimal.valueOf(v.length));

        double naive = 0;
        for (double x : v) {
            naive += x;
        }
        double x87 = Fpu.x87Sum(v);
        double kahan = Arrays.stream(v).sum();          // compensated in the JDK

        report("Java for loop (binary64)", naive, exact);
        report("x87 80-bit accumulator", x87, exact);
        report("DoubleStream.sum (compensated)", kahan, exact);
    }

    static void report(String name, double value, BigDecimal exact) {
        double ulps = new BigDecimal(value).subtract(exact).abs().doubleValue() / Math.ulp(exact.doubleValue());
        System.out.printf("%-32s %-22s error = %,.1f ulp%n", name, value, ulps);
    }
}
