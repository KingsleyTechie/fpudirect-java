import java.util.*;

/** Case study: batch monitoring of floating point faults in a patient record pipeline.
 *  Computes BMI, Cockcroft Gault clearance and a logistic risk score for 1,000,000 records
 *  in batches of 1,000, with injected faults, under three policies. */
public class FlagMonitor {
    static final int N = 1_000_000, B = 1000;
    public static void main(String[] a) {
        Random r = new Random(11);
        double[] wt = new double[N], ht = new double[N], age = new double[N], scr = new double[N], z = new double[N];
        int[] fault = new int[N];   // 0 none, 1 weight zero, 2 height zero, 3 creatinine negative under sqrt term, 4 huge logit, 5 NaN input
        for (int i = 0; i < N; i++) {
            wt[i] = 50 + 40 * r.nextDouble(); ht[i] = 1.5 + 0.4 * r.nextDouble(); age[i] = 18 + r.nextInt(77); scr[i] = 0.5 + r.nextDouble(); z[i] = -3 + 6 * r.nextDouble();
            if (r.nextDouble() < 0.001) { int k = 1 + r.nextInt(5); fault[i] = k;
                switch (k) { case 1 -> wt[i] = 0; case 2 -> ht[i] = 0; case 3 -> scr[i] = -1; case 4 -> z[i] = 1000; case 5 -> wt[i] = Double.NaN; } }
        }
        int[] faultBatches = new int[N / B]; int nFault = 0, faultyBatches = 0;
        for (int i = 0; i < N; i++) if (fault[i] != 0) { nFault++; if (faultBatches[i / B]++ == 0) faultyBatches++; }
        double[] out = new double[3 * N];
        StringBuilder sb = new StringBuilder("policy|faulty_batches|flagged_batches|missed_batches|false_alarm_batches|ms\n");
        for (int pass = 0; pass < 6; pass++) {             // passes 0 to 2 warm up, 3 to 5 measured
            int policy = pass % 3; long t0 = System.nanoTime(); int flagged = 0, missed = 0, fa = 0;
            for (int b = 0; b < N / B; b++) {
                if (policy == 2) FpuDirect.clearFlags();
                boolean bad = false;
                for (int i = b * B; i < (b + 1) * B; i++) {
                    double bmi = wt[i] / (ht[i] * ht[i]);
                    double crcl = (140 - age[i]) * wt[i] / (72 * scr[i]);
                    double risk = 1 / (1 + Math.exp(-z[i])) * Math.sqrt(scr[i]);
                    out[3 * i] = bmi; out[3 * i + 1] = crcl; out[3 * i + 2] = risk;
                    if (policy == 1 && !(Double.isFinite(bmi) && Double.isFinite(crcl) && Double.isFinite(risk))) bad = true;
                }
                if (policy == 2) { List<String> f = FpuDirect.raisedFlags(); f.remove("inexact"); f.remove("underflow"); f.remove("denormal"); bad = !f.isEmpty(); }
                if (bad) flagged++;
                if (faultBatches[b] > 0 && !bad) missed++;
                if (faultBatches[b] == 0 && bad) fa++;
            }
            double ms = (System.nanoTime() - t0) / 1e6;
            if (pass >= 3) sb.append(new String[]{"no checks", "explicit check of every result", "hardware flags once per batch"}[policy])
                    .append("|").append(faultyBatches).append("|").append(flagged).append("|").append(missed).append("|").append(fa).append("|").append(String.format(Locale.ROOT, "%.1f", ms)).append("\n");
        }
        // which fault types do the flags catch? one record each
        for (int k = 1; k <= 5; k++) {
            double w = 70, h = 1.7, s = 1.0, zz = 0.5;
            switch (k) { case 1 -> w = 0; case 2 -> h = 0; case 3 -> s = -1; case 4 -> zz = 1000; case 5 -> w = Double.NaN; }
            FpuDirect.clearFlags();
            double bmi = w / (h * h), crcl = (140 - 50) * w / (72 * s), risk = 1 / (1 + Math.exp(-zz)) * Math.sqrt(s);
            List<String> f = FpuDirect.raisedFlags(); f.remove("inexact");
            sb.append("type ").append(new String[]{"", "weight recorded as 0", "height recorded as 0", "negative creatinine", "logit of 1000", "missing weight stored as NaN"}[k]).append("|")
              .append(bmi).append(" ").append(crcl).append(" ").append(risk).append("|").append(f.isEmpty() ? "none" : String.join(", ", f)).append("|||\n");
        }
        System.out.print(sb);
    }
}
