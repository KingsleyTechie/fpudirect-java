import java.io.*;
import java.lang.foreign.MemorySegment;
import java.math.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.DoubleSupplier;
import jdk.incubator.vector.*;

/**
 * Experiments for the Java paper: direct floating point unit access from Java.
 * Compile: javac --release 21 --enable-preview --add-modules jdk.incubator.vector -d out src/*.java
 * Run:     java --enable-preview --add-modules jdk.incubator.vector --enable-native-access=ALL-UNNAMED -cp out ExperimentsJava
 * Writes CSV files to results/java_*.csv (run from the paper/ directory)
 */
public class ExperimentsJava {
    static final String OUT = "results/";
    static final Random RNG = new Random(42);
    static final MathContext MC = new MathContext(60);

    // ------------------------------------------------------------ helpers
    static double bestSeconds(DoubleSupplier f, int warm, int reps) {
        double sink = 0; for (int i = 0; i < warm; i++) sink += f.getAsDouble();
        long best = Long.MAX_VALUE;
        for (int r = 0; r < reps; r++) { long t = System.nanoTime(); sink += f.getAsDouble(); best = Math.min(best, System.nanoTime() - t); }
        if (sink == 42.4242) System.out.print("");
        return best / 1e9;
    }
    static BigDecimal exactSum(double[] a) { BigDecimal s = BigDecimal.ZERO; for (double x : a) s = s.add(new BigDecimal(x)); return s; }
    static double ulps(double v, BigDecimal exact) {
        double r = exact.doubleValue();
        return new BigDecimal(v).subtract(exact).abs().divide(new BigDecimal(Math.ulp(r)), MC).doubleValue();
    }
    static PrintWriter csv(String name, String header) throws IOException { PrintWriter w = new PrintWriter(new FileWriter(OUT + name)); w.println(header); return w; }

    static double loopSum(double[] a) { double s = 0; for (double x : a) s += x; return s; }
    static double kahanSum(double[] a) { double s = 0, c = 0; for (double x : a) { double y = x - c, t = s + y; c = (t - s) - y; s = t; } return s; }
    static final VectorSpecies<Double> SP = DoubleVector.SPECIES_PREFERRED;
    static double vectorSum(double[] a) {
        DoubleVector acc = DoubleVector.zero(SP); int i = 0, ub = SP.loopBound(a.length);
        for (; i < ub; i += SP.length()) acc = acc.add(DoubleVector.fromArray(SP, a, i));
        double s = acc.reduceLanes(VectorOperators.ADD);
        for (; i < a.length; i++) s += a[i];
        return s;
    }

    // ------------------------------------------------------------ J1 summation
    static void j1() throws IOException {
        int N = 10_000_000;
        double[] inf = new double[N]; Arrays.fill(inf, 0.1);
        double[] dose = new double[N]; for (int i = 0; i < N; i++) dose[i] = Math.exp(3.0 + RNG.nextGaussian());
        PrintWriter w = csv("java_j1_summation.csv", "dataset|method|kind|value|ulp_error|ns_per_element");
        for (Object[] ds : new Object[][]{{"Infusion increments, 0.1 mL", inf}, {"Drug doses, lognormal mg", dose}}) {
            String name = (String) ds[0]; double[] a = (double[]) ds[1];
            BigDecimal ex = exactSum(a); MemorySegment seg = FpuDirect.offHeap(a);
            Object[][] m = {
                {"Java for loop (C2 JIT)", "JIT compiled, SSE2 double", (DoubleSupplier) () -> loopSum(a)},
                {"DoubleStream.sum()", "library, compensated", (DoubleSupplier) () -> Arrays.stream(a).sum()},
                {"Kahan loop in Java", "JIT compiled, compensated", (DoubleSupplier) () -> kahanSum(a)},
                {"Vector API reduction", "SIMD lanes, double", (DoubleSupplier) () -> vectorSum(a)},
                {"JNI C double", "native, SSE2 double", (DoubleSupplier) () -> FpuJni.sum(a)},
                {"JNI C long double", "native, x87 80 bit", (DoubleSupplier) () -> FpuJni.sumLongDouble(a)},
                {"FFM direct SSE2 code", "machine code, 53 bit", (DoubleSupplier) () -> FpuDirect.sseSum(seg, a.length)},
                {"FFM direct x87 code", "machine code, 64 bit", (DoubleSupplier) () -> FpuDirect.x87Sum(seg, a.length)},
            };
            for (Object[] r : m) {
                DoubleSupplier f = (DoubleSupplier) r[2]; double v = f.getAsDouble(); double t = bestSeconds(f, 5, 7);
                w.printf(Locale.ROOT, "%s|%s|%s|%s|%.3f|%.4f%n", name, r[0], r[1], Double.toString(v), ulps(v, ex), 1e9 * t / N);
            }
            long t0 = System.nanoTime(); BigDecimal e2 = exactSum(a); double tb = (System.nanoTime() - t0) / 1e9;
            w.printf(Locale.ROOT, "%s|%s|%s|%s|%.3f|%.4f%n", name, "BigDecimal exact", "software, exact", Double.toString(e2.doubleValue()), 0.0, 1e9 * tb / N);
        }
        w.close(); System.out.println("J1 done");
    }

    // ------------------------------------------------------------ J2 variance versus conditioning
    static BigDecimal exactVar(double[] a) {
        BigDecimal s1 = BigDecimal.ZERO, s2 = BigDecimal.ZERO;
        for (double x : a) { BigDecimal b = new BigDecimal(x); s1 = s1.add(b); s2 = s2.add(b.multiply(b)); }
        BigDecimal n = BigDecimal.valueOf(a.length);
        return n.multiply(s2).subtract(s1.multiply(s1)).divide(n.multiply(n.subtract(BigDecimal.ONE)), MC);
    }
    static double naiveVar(double[] a) { double s = 0, q = 0; for (double x : a) { s += x; q += x * x; } int n = a.length; return (q - s * s / n) / (n - 1); }
    static double welford(double[] a) { double m = 0, s = 0; int k = 0; for (double x : a) { k++; double d = x - m; m += d / k; s += d * (x - m); } return s / (k - 1); }
    static double twoPass(double[] a) { double m = 0; for (double x : a) m += x; m /= a.length; double s = 0; for (double x : a) s += (x - m) * (x - m); return s / (a.length - 1); }
    static double fmaVar(double[] a) { double s = 0, q = 0; for (double x : a) { s += x; q = Math.fma(x, x, q); } int n = a.length; return Math.fma(-s, s / n, q) / (n - 1); }

    static void j2() throws IOException {
        int n = 100_000; double[] z = new double[n]; for (int i = 0; i < n; i++) z[i] = RNG.nextGaussian();
        PrintWriter w = csv("java_j2_variance.csv", "log10_kappa|method|rel_error");
        for (int lk = 0; lk <= 18; lk++) {
            double M = Math.pow(10, lk / 2.0); double[] a = new double[n]; for (int i = 0; i < n; i++) a[i] = M + z[i];
            BigDecimal ex = exactVar(a); MemorySegment seg = FpuDirect.offHeap(a);
            double mean = loopSum(a) / n; double kappa = Math.log10(mean * mean / ex.doubleValue());
            Object[][] m = {{"double, one pass", naiveVar(a)}, {"double, one pass with Math.fma", fmaVar(a)},
                    {"x87 80 bit, one pass (FFM direct)", FpuDirect.x87Var(seg, n)}, {"Welford, double", welford(a)}, {"two pass, double", twoPass(a)}};
            for (Object[] r : m) {
                double v = (double) r[1];
                double rel = new BigDecimal(v).subtract(ex).abs().divide(ex, MC).doubleValue();
                w.printf(Locale.ROOT, "%.4f|%s|%.6e%n", kappa, r[0], rel);
            }
        }
        w.close(); System.out.println("J2 done");
    }

    // ------------------------------------------------------------ J3 rounding control, interpreter, JIT, javac folding, threads
    static final double ONE = 1.0, THREE = 3.0;               // compile time constants: javac folds ONE / THREE
    static double divFolded() { return ONE / THREE; }
    static double divRuntime(double a, double b) { return a / b; }
    static double hotLoop(double a, double b, int k) { double s = 0; for (int i = 0; i < k; i++) s += a / (b + (i & 1) * 0.0); return s / k; }

    static double cg(double age, double wt, double scr, boolean f) { double v = (140.0 - age) * wt / (72.0 * scr); return f ? v * 0.85 : v; }
    static double[] cgInterval(double age, double wt, double scr, boolean f) {
        FpuDirect.setRounding(FpuDirect.ROUND_DOWN); double numLo = (140.0 - age) * wt, denLo = 72.0 * scr;
        FpuDirect.setRounding(FpuDirect.ROUND_UP);   double numHi = (140.0 - age) * wt, denHi = 72.0 * scr, hi = numHi / denLo; if (f) hi = hi * 0.85;
        FpuDirect.setRounding(FpuDirect.ROUND_DOWN); double lo = numLo / denHi; if (f) lo = lo * 0.85;
        FpuDirect.setRounding(FpuDirect.ROUND_NEAREST);
        return new double[]{lo, hi};
    }
    /** Same enclosure, but every rounded operation is a call into machine code, which the JIT cannot fold or merge. */
    static double[] cgIntervalNative(double age, double wt, double scr, boolean f) {
        double d = 140.0 - age;                                   // exact: both are small integers
        FpuDirect.setRounding(FpuDirect.ROUND_DOWN); double numLo = FpuDirect.mul(d, wt), denLo = FpuDirect.mul(72.0, scr);
        FpuDirect.setRounding(FpuDirect.ROUND_UP);   double numHi = FpuDirect.mul(d, wt), denHi = FpuDirect.mul(72.0, scr), hi = FpuDirect.div(numHi, denLo); if (f) hi = FpuDirect.mul(hi, 0.85);
        FpuDirect.setRounding(FpuDirect.ROUND_DOWN); double lo = FpuDirect.div(numLo, denHi); if (f) lo = FpuDirect.mul(lo, 0.85);
        FpuDirect.setRounding(FpuDirect.ROUND_NEAREST);
        return new double[]{lo, hi};
    }
    static BigDecimal cgExact(double age, double wt, double scr, boolean f) {
        BigDecimal v = new BigDecimal(140.0).subtract(new BigDecimal(age)).multiply(new BigDecimal(wt)).divide(new BigDecimal(72.0).multiply(new BigDecimal(scr)), MC);
        return f ? v.multiply(new BigDecimal(0.85)) : v;
    }

    static void j3() throws Exception {
        PrintWriter w = csv("java_j3_rounding.csv", "item,value");
        double a = 1.0, b = 3.0;
        // warm up the hot loop so that C2 compiles it under round to nearest
        double warm = 0; for (int i = 0; i < 20_000; i++) warm += hotLoop(a, b, 1000);
        FpuDirect.setRounding(FpuDirect.ROUND_UP);
        double rtUp = divRuntime(a, b), fUp = divFolded(), hotUp = hotLoop(a, b, 1000), sqUp = Math.sqrt(2.0), sqStrictUp = StrictMath.sqrt(2.0);
        int modeSameThread = FpuDirect.roundingMode();
        final int[] other = new int[1]; Thread th = new Thread(() -> other[0] = FpuDirect.roundingMode()); th.start(); th.join();
        System.gc(); int afterGc = FpuDirect.roundingMode();
        int jniSees = (FpuJni.getMxcsr() >>> 13) & 3;
        FpuDirect.setRounding(FpuDirect.ROUND_DOWN);
        double rtDn = divRuntime(a, b), fDn = divFolded(), hotDn = hotLoop(a, b, 1000), sqDn = Math.sqrt(2.0);
        FpuDirect.setRounding(FpuDirect.ROUND_NEAREST);
        double rtNe = divRuntime(a, b);
        w.println("runtime_up," + Double.toHexString(rtUp)); w.println("runtime_down," + Double.toHexString(rtDn)); w.println("runtime_nearest," + Double.toHexString(rtNe));
        w.println("folded_up," + Double.toHexString(fUp)); w.println("folded_down," + Double.toHexString(fDn));
        w.println("jit_loop_up," + Double.toHexString(hotUp)); w.println("jit_loop_down," + Double.toHexString(hotDn));
        w.println("sqrt2_up," + Double.toHexString(sqUp)); w.println("sqrt2_down," + Double.toHexString(sqDn)); w.println("strict_sqrt2_up," + Double.toHexString(sqStrictUp));
        w.println("mode_same_thread," + modeSameThread); w.println("mode_new_thread," + other[0]); w.println("mode_after_gc," + afterGc); w.println("mode_seen_by_jni," + jniSees);
        // Cockcroft Gault bounds on 100,000 synthetic patients
        int n = 100_000; double[] age = new double[n], wt = new double[n], scr = new double[n]; boolean[] fem = new boolean[n];
        for (int i = 0; i < n; i++) { age[i] = 18 + RNG.nextInt(77); wt[i] = Math.round(Math.min(180, Math.max(35, 72 + 15 * RNG.nextGaussian())) * 10) / 10.0;
            scr[i] = Math.round(Math.min(8, Math.max(0.3, Math.exp(0.35 * RNG.nextGaussian()))) * 100) / 100.0; fem[i] = RNG.nextBoolean(); }
        double[] near = new double[n], dn = new double[n], up = new double[n];
        for (int i = 0; i < n; i++) near[i] = cg(age[i], wt[i], scr[i], fem[i]);
        FpuDirect.setRounding(FpuDirect.ROUND_DOWN); for (int i = 0; i < n; i++) dn[i] = cg(age[i], wt[i], scr[i], fem[i]);
        FpuDirect.setRounding(FpuDirect.ROUND_UP); for (int i = 0; i < n; i++) up[i] = cg(age[i], wt[i], scr[i], fem[i]);
        FpuDirect.setRounding(FpuDirect.ROUND_NEAREST);
        int encNaive = 0, encIv = 0; double widthIv = 0, widthMax = 0;
        double[][] iv = new double[n][];
        for (int i = 0; i < n; i++) { iv[i] = cgInterval(age[i], wt[i], scr[i], fem[i]); double wd = (iv[i][1] - iv[i][0]) / Math.ulp(near[i]); widthIv += wd; widthMax = Math.max(widthMax, wd); }
        for (int i = 0; i < 2000; i++) {
            BigDecimal e = cgExact(age[i], wt[i], scr[i], fem[i]);
            if (new BigDecimal(dn[i]).compareTo(e) <= 0 && e.compareTo(new BigDecimal(up[i])) <= 0) encNaive++;
            if (new BigDecimal(iv[i][0]).compareTo(e) <= 0 && e.compareTo(new BigDecimal(iv[i][1])) <= 0) encIv++;
        }
        double tNear = bestSeconds(() -> { double s = 0; for (int i = 0; i < n; i++) s += cg(age[i], wt[i], scr[i], fem[i]); return s; }, 5, 7);
        double tIv = bestSeconds(() -> { double s = 0; for (int i = 0; i < n; i++) s += cgInterval(age[i], wt[i], scr[i], fem[i])[0]; return s; }, 3, 5);
        w.println("cg_naive_mode_switch_enclosed_of_2000," + encNaive); w.println("cg_interval_enclosed_of_2000," + encIv);
        w.printf(Locale.ROOT, "cg_interval_width_ulps_mean,%.3f%n", widthIv / n); w.printf(Locale.ROOT, "cg_interval_width_ulps_max,%.1f%n", widthMax);
        w.printf(Locale.ROOT, "time_nearest_ns_per_patient,%.2f%n", 1e9 * tNear / n); w.printf(Locale.ROOT, "time_interval_ns_per_patient,%.2f%n", 1e9 * tIv / n);
        w.close(); System.out.println("J3 done");
    }

    // ------------------------------------------------------------ J4 exception flags
    static volatile double V0 = 0.0, VH = 1.7, VBIG = 1e200, VTINY = 1e-200, VNEG = -4.0, V1000 = 1000.0;
    static void j4() throws IOException {
        PrintWriter w = csv("java_j4_flags.csv", "case|path|result|hardware_flags");
        Object[][] cases = {
            {"BMI with weight recorded as 0 kg, divided the wrong way: height / weight", (DoubleSupplier) () -> VH / V0, (DoubleSupplier) () -> FpuDirect.div(VH, V0)},
            {"0 / 0 (missing value coded as zero)", (DoubleSupplier) () -> V0 / V0, (DoubleSupplier) () -> FpuDirect.div(V0, V0)},
            {"Overflow: product of two large intermediate values", (DoubleSupplier) () -> VBIG * VBIG, (DoubleSupplier) () -> FpuDirect.mul(VBIG, VBIG)},
            {"Underflow: product of two tiny likelihoods", (DoubleSupplier) () -> VTINY * VTINY, (DoubleSupplier) () -> FpuDirect.mul(VTINY, VTINY)},
            {"Underflow, constants folded by javac: 1e-200 * 1e-200", (DoubleSupplier) () -> 1e-200 * 1e-200, null},
            {"Square root of a negative corrected value", (DoubleSupplier) () -> Math.sqrt(VNEG), (DoubleSupplier) () -> FpuDirect.fsqrt(VNEG)},
            {"exp(1000) in a logistic risk model", (DoubleSupplier) () -> Math.exp(V1000), null},
        };
        for (Object[] c : cases) {
            for (int k = 1; k <= 2; k++) {
                DoubleSupplier f = (DoubleSupplier) c[k]; String path = k == 1 ? "Java double" : "direct machine code";
                if (f == null) { w.println(c[0] + "|" + path + "|n/a|none"); continue; }
                FpuDirect.clearFlags(); String res;
                try { res = Double.toString(f.getAsDouble()); } catch (ArithmeticException e) { res = "ArithmeticException"; }
                List<String> fl = FpuDirect.raisedFlags(); fl.remove("inexact");
                w.println(c[0] + "|" + path + "|" + res + "|" + (fl.isEmpty() ? "none" : String.join(", ", fl)));
            }
        }
        w.close(); System.out.println("J4 done");
    }

    // ------------------------------------------------------------ J5 hardware sine accuracy
    static void j5() throws IOException {
        List<String> lines = Files.readAllLines(Path.of(OUT + "sin_reference.csv"));
        PrintWriter w = csv("java_j5_fsin.csv", "x,x87_fsin_ulp,math_sin_ulp,strictmath_sin_ulp");
        for (String l : lines.subList(1, lines.size())) {
            String[] p = l.split(","); double x = Double.parseDouble(p[0].replace("0x", "0x").trim() + ""), r = Double.parseDouble(p[1]);
            BigDecimal tr = new BigDecimal(p[2]); BigDecimal u = new BigDecimal(Math.ulp(r));
            double eHw = new BigDecimal(FpuDirect.fsin(x)).subtract(tr).abs().divide(u, MC).doubleValue();
            double eM = new BigDecimal(Math.sin(x)).subtract(tr).abs().divide(u, MC).doubleValue();
            double eS = new BigDecimal(StrictMath.sin(x)).subtract(tr).abs().divide(u, MC).doubleValue();
            w.printf(Locale.ROOT, "%s,%.6e,%.6e,%.6e%n", Double.toString(x), eHw, eM, eS);
        }
        int bad = 0; for (int i = 0; i < 1_000_000; i++) { double v = RNG.nextDouble() * 1e6; if (FpuDirect.fsqrt(v) != Math.sqrt(v)) bad++; }
        w.close(); PrintWriter w2 = csv("java_j5_fsqrt.csv", "fsqrt_mismatch_of_1e6"); w2.println(bad); w2.close();
        System.out.println("J5 done");
    }

    // ------------------------------------------------------------ J6 call overhead and batching
    static void j6() throws IOException {
        PrintWriter w = csv("java_j6_calls.csv", "path|ns_per_call");
        int K = 2_000_000; final double x = 2.5;
        Object[][] c = {
            {"Math.abs (JIT intrinsic)", (DoubleSupplier) () -> { double s = 0; for (int i = 0; i < K; i++) s += Math.abs(x + i); return s; }},
            {"JNI native method", (DoubleSupplier) () -> { double s = 0; for (int i = 0; i < K; i++) s += FpuJni.nop(x + i); return s; }},
            {"FFM downcall, standard", (DoubleSupplier) () -> { double s = 0; for (int i = 0; i < K; i++) s += FpuDirect.nopStandard(x + i); return s; }},
            {"FFM downcall, trivial", (DoubleSupplier) () -> { double s = 0; for (int i = 0; i < K; i++) s += FpuDirect.nop(x + i); return s; }},
        };
        for (Object[] r : c) { double t = bestSeconds((DoubleSupplier) r[1], 5, 7); w.printf(Locale.ROOT, "%s|%.3f%n", r[0], 1e9 * t / K); }
        w.close();
        PrintWriter b = csv("java_j6_batch.csv", "n,per_call_direct_ns,math_sqrt_loop_ns");
        for (int n : new int[]{10, 100, 1000, 10_000, 100_000, 1_000_000}) {
            double[] a = new double[n]; for (int i = 0; i < n; i++) a[i] = 1 + 3 * RNG.nextDouble();
            int warm = Math.max(20, 2_000_000 / n);
            double t1 = bestSeconds(() -> { double s = 0; for (double v : a) s += FpuDirect.fsqrt(v); return s; }, warm, 7);
            double t2 = bestSeconds(() -> { double s = 0; for (double v : a) s += Math.sqrt(v); return s; }, warm, 7);
            b.printf(Locale.ROOT, "%d,%.3f,%.3f%n", n, 1e9 * t1 / n, 1e9 * t2 / n);
        }
        b.close(); System.out.println("J6 done");
    }

    public static void main(String[] args) throws Exception {
        long t0 = System.nanoTime();
        PrintWriter e = csv("java_env.csv", "item,value");
        e.println("java," + System.getProperty("java.vm.name").replace(",", " ") + " " + System.getProperty("java.version"));
        e.println("vector_species," + SP); e.close();
        j1(); j2(); j3(); j4(); j5(); j6();
        System.out.printf("DONE %.1f s%n", (System.nanoTime() - t0) / 1e9);
    }
}
