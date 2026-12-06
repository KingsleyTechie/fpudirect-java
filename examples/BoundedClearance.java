/*
 * SPDX-License-Identifier: MIT
 *
 * Creatinine clearance (Cockcroft-Gault) with a guaranteed enclosure.
 *
 *   mvn -q compile
 *   java --enable-native-access=ALL-UNNAMED -cp target/classes examples/BoundedClearance.java
 */
import io.github.kingsleytechie.fpudirect.Interval;

public class BoundedClearance {

    record Patient(String id, double age, double weightKg, double creatinineMgDl, boolean female) { }

    static Interval clearance(Patient p) {
        Interval crcl = Interval.point(140).sub(p.age()).mul(p.weightKg())
                .div(Interval.point(72).mul(p.creatinineMgDl()));
        // 0.85 is not a binary fraction: enclose the decimal constant itself.
        return p.female() ? crcl.mul(Interval.of("0.85")) : crcl;
    }

    public static void main(String[] args) {
        Patient[] patients = {
            new Patient("P-001", 67, 58.3, 1.13, true),
            new Patient("P-002", 45, 82.7, 0.91, false),
            new Patient("P-003", 83, 49.9, 1.87, true),
        };
        System.out.printf("%-6s %22s %22s %8s%n", "id", "lower (mL/min)", "upper (mL/min)", "ulps");
        for (Patient p : patients) {
            Interval c = clearance(p);
            long ulps = Math.round(c.width() / Math.ulp(c.mid()));
            System.out.printf("%-6s %22.17g %22.17g %8d%n", p.id(), c.lo(), c.hi(), ulps);
        }
    }
}
