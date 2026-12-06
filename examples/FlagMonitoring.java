/*
 * SPDX-License-Identifier: MIT
 *
 * Batch monitoring: run ordinary Java arithmetic over a batch of records and
 * ask the hardware afterwards whether anything overflowed, divided by zero or
 * produced an invalid result. Java itself reports none of these.
 *
 *   mvn -q compile
 *   java --enable-native-access=ALL-UNNAMED -cp target/classes examples/FlagMonitoring.java
 */
import io.github.kingsleytechie.fpudirect.Fpu;
import io.github.kingsleytechie.fpudirect.FpuFlag;

import java.util.EnumSet;
import java.util.Set;

public class FlagMonitoring {

    static double bmi(double weightKg, double heightM) {
        return weightKg / (heightM * heightM);
    }

    public static void main(String[] args) {
        double[][] batches = {
            {70.0, 1.75, 82.0, 1.80, 55.0, 1.62},   // clean
            {70.0, 1.75, 82.0, 0.00, 55.0, 1.62},   // height recorded as zero
        };
        for (int b = 0; b < batches.length; b++) {
            double[] rec = batches[b];
            Fpu.clearFlags();
            double total = 0;
            for (int i = 0; i < rec.length; i += 2) {
                total += bmi(rec[i], rec[i + 1]);     // plain Java: no exception, ever
            }
            Set<FpuFlag> raised = EnumSet.noneOf(FpuFlag.class);
            raised.addAll(Fpu.flags());
            raised.retainAll(FpuFlag.ERRORS);
            System.out.printf("batch %d: mean BMI = %s, hardware flags = %s -> %s%n",
                    b, total / (rec.length / 2), raised, raised.isEmpty() ? "accept" : "send for review");
        }
    }
}
