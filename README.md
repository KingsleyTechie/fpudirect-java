# FpuDirect for Java

[![CI](https://github.com/KingsleyTechie/fpudirect-java/actions/workflows/ci.yml/badge.svg)](https://github.com/KingsleyTechie/fpudirect-java/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
![Java 22+](https://img.shields.io/badge/java-22%2B-orange)
![Platform](https://img.shields.io/badge/platform-linux--x86__64-lightgrey)

**Direct access to the x86-64 floating point unit from Java — IEEE 754 exception
flags, directed rounding, guaranteed interval arithmetic and x87 extended
precision — through the Foreign Function and Memory API. No JNI. No C compiler.**

Java fixes the rounding mode to round-to-nearest, never tells you that an
operation overflowed or divided by zero, and never uses the 80-bit x87
registers that FORTRAN and C programs have relied on since the 8087. FpuDirect
gives those features back, using 22 small, reviewed machine-code routines
(about 360 bytes in total) that are loaded into a write-xor-execute page and
called as ordinary method handles.

```java
// 1. Ask the hardware whether a batch of plain Java arithmetic went wrong.
Fpu.clearFlags();
double bmi = weightKg / (heightM * heightM);      // Java: silently Infinity if height is 0
if (Fpu.errorRaised()) reject(batch);             // hardware: DIVIDE_BY_ZERO

// 2. Compute a clinical formula with a guaranteed enclosure of the exact result.
Interval crcl = Interval.point(140).sub(age).mul(weightKg)
        .div(Interval.point(72).mul(creatinine));  // [44.46306538839723, 44.46306538839727]

// 3. Change the rounding mode for a region of code.
try (var up = Fpu.withRoundingMode(RoundingMode.UP)) {
    upper = Fpu.div(dose, volume);
}
```

---

## Contents

- [Why](#why)
- [Requirements](#requirements)
- [Installation](#installation)
- [Usage](#usage)
- [How it works](#how-it-works)
- [What the measurements say](#what-the-measurements-say)
- [Correctness rules you must know](#correctness-rules-you-must-know)
- [Safety](#safety)
- [Building from source](#building-from-source)
- [Reproducing the paper](#reproducing-the-paper)
- [Citing](#citing)
- [License](#license)

## Why

| You need | Plain Java | FpuDirect |
|---|---|---|
| Know whether a computation overflowed, divided by zero or produced NaN | not possible | `Fpu.flags()`, `Fpu.errorRaised()` |
| A result that is *guaranteed* to contain the exact value | `BigDecimal` (µs per formula, exact only for + − ×) | `Interval` (≈270 ns for a full Cockcroft–Gault evaluation) |
| Round up or down instead of to nearest | not possible | `Fpu.withRoundingMode(...)` |
| Reproduce legacy 80-bit `long double` / FORTRAN results | not possible | `Fpu.x87Sum`, `Fpu.x87Variance` |

FpuDirect was developed for medical data processing — infusion totals, dose
bounds, monitoring pipelines — but nothing in it is domain specific.

## Requirements

| | |
|---|---|
| Java | 22 or later (the FFM API is final from JDK 22, [JEP 454](https://openjdk.org/jeps/454)) |
| OS / CPU | Linux on x86-64 (System V AMD64 ABI). `Fpu.isSupported()` reports `false` elsewhere. |
| JVM flag | `--enable-native-access=ALL-UNNAMED` (or your module name) |

macOS (x86-64), Windows (different calling convention) and AArch64 (no x87;
rounding and flags live in FPCR/FPSR) are not supported yet — see the
[roadmap](CHANGELOG.md#roadmap).

## Installation

FpuDirect has no runtime dependencies. Until it is published to Maven Central,
install it locally:

```bash
git clone https://github.com/KingsleyTechie/fpudirect-java.git
cd fpudirect-java
mvn install
```

```xml
<dependency>
  <groupId>io.github.kingsleytechie</groupId>
  <artifactId>fpudirect</artifactId>
  <version>1.0.0</version>
</dependency>
```

Run your application with native access enabled:

```bash
java --enable-native-access=ALL-UNNAMED -jar app.jar
```

## Usage

### Exception flags

The IEEE 754 flags are *sticky*: clear them once, run any amount of ordinary
Java code, read them once.

```java
Fpu.clearFlags();
for (Record r : batch) {
    r.bmi  = r.weight / (r.height * r.height);
    r.risk = 1 / (1 + Math.exp(-r.logit)) * Math.sqrt(r.creatinine);
}
Set<FpuFlag> raised = Fpu.flags();   // e.g. [DIVIDE_BY_ZERO, INVALID, INEXACT]
if (Fpu.errorRaised()) { ... }       // INVALID, DIVIDE_BY_ZERO or OVERFLOW
```

Flags catch faults that *create* an infinity or NaN. They do not catch a NaN
that was already in the input (quiet NaNs propagate without raising
anything), nor a plausible but wrong value such as a weight of zero. They
complement input validation; they do not replace it.

### Interval arithmetic

```java
Interval x = Interval.of("0.1");          // narrowest interval containing decimal 0.1
Interval y = new Interval(1.5, 2.5);
Interval z = x.add(y).mul(y).div(3).sqrt();
z.lo(); z.hi(); z.contains(v); z.width();
```

Every operation rounds the lower bound toward −∞ and the upper bound toward
+∞ using hardware rounding, so the enclosure is guaranteed for all real values
in the operands. The test suite checks this against `BigDecimal` on tens of
thousands of random cases, including after C2 compilation.

### Rounding mode

```java
try (var down = Fpu.withRoundingMode(RoundingMode.DOWN)) {
    lower = Fpu.div(a, b);     // use Fpu operations, not '/', inside the region (see rules)
}
```

### Extended precision

```java
double total = Fpu.x87Sum(values);          // 64-bit significand accumulator, one final rounding
double var   = Fpu.x87Variance(values);     // legacy one-pass formula in 80-bit registers
```

For new code prefer `DoubleStream.sum()` (compensated) and a two-pass or
Welford variance: they are more accurate than 80-bit hardware.

Runnable examples are in [`examples/`](examples):

```bash
mvn -q compile
java --enable-native-access=ALL-UNNAMED -cp target/classes examples/BoundedClearance.java
java --enable-native-access=ALL-UNNAMED -cp target/classes examples/FlagMonitoring.java
java --enable-native-access=ALL-UNNAMED -cp target/classes examples/ExtendedPrecisionSum.java
```

## How it works

```
asm/*.asm ──nasm──▶ flat binaries ──asm/build.sh──▶ kernels.properties (hex + SHA-256)
                                                          │  (on the classpath)
                                                          ▼
                              verify digests ─▶ mmap(RW) ─▶ copy ─▶ mprotect(RX)
                                                          │
                                                          ▼
                     Linker.downcallHandle(address, descriptor, critical) ─▶ MethodHandle
```

1. Each routine is written in NASM assembly (`asm/`), following the System V
   AMD64 calling convention, using only the red zone, with no system calls and
   no callbacks into Java.
2. `asm/build.sh` assembles them and records the bytes and their SHA-256
   digests. CI rebuilds the table and fails if it differs from the committed one.
3. At first use, `KernelLibrary` verifies every digest, maps an anonymous
   read-write page, copies the routines, then switches the page to
   read-execute with `mprotect`. The memory is never writable and executable
   at the same time.
4. Each routine is bound with `Linker.Option.critical`, which is valid because
   the routines are short leaf functions; a call costs a few nanoseconds.
5. On processors with AVX, the scalar operations are bound to VEX-encoded
   twins (`avx_*.asm`). HotSpot's compiled code uses VEX/EVEX instructions, and
   calling legacy-SSE code from it triggers an SSE/AVX state-transition
   penalty: on the AVX-512 test machine an interval multiplication took
   1.4 µs with legacy encoding and 65 ns with VEX encoding. CPU support is
   detected once with `CPUID`/`XGETBV` (`asm/has_avx.asm`).

See [`docs/design.md`](docs/design.md) for the full design and the reasoning
behind each decision.

## What the measurements say

From the accompanying paper (OpenJDK 21, Intel Xeon 2.1 GHz), summarised in
[`docs/results.md`](docs/results.md):

| Experiment | Result |
|---|---|
| Sum of 10⁷ × 0.1 mL | naive loop 1,383,191 ulp · x87 748 ulp · Kahan / `DoubleStream.sum` 0.5 ulp |
| One-pass variance, κ = 10¹⁶ | double: relative error 60 · x87: 0.11 · two-pass: 3.4 × 10⁻¹³ |
| Interval bounds with Java operators | 100 % valid interpreted · **21.6 %** under C1 · **6.6 %** under C2 |
| Interval bounds with FpuDirect operations | 100 % valid in all three execution modes |
| `FSIN` near multiples of π | up to 6 × 10¹⁴ ulp error (`Math.sin` ≤ 0.5 ulp) |
| Call overhead | FFM critical 3.8 ns · JNI 10.4 ns · FFM standard 11.2 ns |

## Correctness rules you must know

These are not limitations of FpuDirect; they follow from the Java
specification and were all observed experimentally.

1. **The JIT ignores the rounding mode.** C1 and C2 assume round-to-nearest
   and legally merge or move `+ - * /` across a mode change. Inside a
   directed-rounding region use `Fpu.add/sub/mul/div/sqrt` or `Interval`.
2. **`javac` folds constants.** `ONE / THREE` with `static final` operands is
   computed at compile time, under round-to-nearest, and raises no flags.
3. **MXCSR is per thread.** New threads start in round-to-nearest. Set the
   mode inside the thread that needs it.
4. **Library functions are not covered.** `Math.exp`, `Math.log`, `Math.sin`
   do not promise to honour the rounding mode; only `+ - * / sqrt` do.
5. **Do not use `x87Sin` / `x87Sqrt` for real results.** They exist to study
   and reproduce hardware behaviour.

## Safety

FpuDirect executes native code and therefore requires native access. The
routines are small enough to review in full (`asm/`), their bytes are
pinned by SHA-256, and the code page is never writable while executable.
Please read [SECURITY.md](SECURITY.md) before deploying in regulated
environments and report vulnerabilities privately as described there.

## Building from source

```bash
asm/build.sh          # optional: only after changing asm/*.asm (needs nasm)
mvn verify            # compile with -Werror, run the test suite
mvn -P release package  # adds sources and javadoc jars
```

## Reproducing the paper

[`paper/`](paper) contains the code exactly as used for the paper (Java 21,
FFM preview, JNI comparison library) and the raw CSV results. `paper/run.sh`
regenerates every result in under a minute on a Linux x86-64 machine with
JDK 21 and GCC.

## Citing

If you use FpuDirect in research, please cite the paper (see
[`CITATION.cff`](CITATION.cff)):

> C. B. Ndeekor and N. K. Ugwumba. *Direct Access to the Floating Point Unit
> from Java: Machine Code Execution through the Foreign Function and Memory
> API, JIT Compiler Hazards and a Medical Data Processing Case Study.*
> Department of Computer Science, University of Port Harcourt, 2026.

A companion library for Python is available at
[fpudirect-python](https://github.com/KingsleyTechie/fpudirect-python).

## License

[MIT](LICENSE) © 2026 Clement Barisua Ndeekor and Nnaemeka Kingsley Ugwumba
