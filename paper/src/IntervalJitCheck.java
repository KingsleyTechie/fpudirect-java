import java.math.*;
import java.util.*;

/** Checks whether directed rounding survives JIT compilation: computes Cockcroft Gault enclosures
 *  for many patients and verifies every 50th against exact BigDecimal arithmetic.
 *  Run under -Xint, -XX:TieredStopAtLevel=1 (C1 only) and the default (C2). */
public class IntervalJitCheck {
    public static void main(String[] args) {
        boolean nativeOps = args.length > 1 && args[1].equals("native"); Random r = new Random(7); long t0 = System.nanoTime(); int n = 400_000; int checked = 0, enclosed = 0, degenerate = 0, firstFail = -1;
        MathContext mc = new MathContext(60);
        for (int i = 0; i < n; i++) {
            double age = 18 + r.nextInt(77), wt = Math.round((72 + 15 * r.nextGaussian()) * 10) / 10.0, scr = Math.round(Math.exp(0.35 * r.nextGaussian()) * 100) / 100.0;
            if (wt < 35) wt = 35; if (scr < 0.3) scr = 0.3; boolean f = r.nextBoolean();
            double[] iv = nativeOps ? ExperimentsJava.cgIntervalNative(age, wt, scr, f) : ExperimentsJava.cgInterval(age, wt, scr, f);
            if (iv[0] == iv[1]) degenerate++;
            if (i % 50 == 0) {
                BigDecimal e = ExperimentsJava.cgExact(age, wt, scr, f); checked++;
                boolean ok = new BigDecimal(iv[0]).compareTo(e) <= 0 && e.compareTo(new BigDecimal(iv[1])) <= 0;
                if (ok) enclosed++; else if (firstFail < 0) firstFail = i;
            }
        }
        System.out.printf(Locale.ROOT, "%s|%s|%d|%d|%d|%d|%.1f%n", args.length > 0 ? args[0] : "default", nativeOps ? "machine code operations" : "Java operators", checked, enclosed, degenerate, firstFail, (System.nanoTime() - t0) / 1e6);
    }
}
