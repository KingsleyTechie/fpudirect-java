# Measured results

Summary of the measurements reported in the accompanying paper. Raw data:
[`paper/results/`](../paper/results). Environment: OpenJDK 21.0.12 (HotSpot),
Intel Xeon 2.1 GHz with AVX-512, Linux x86-64. Timings are best of seven runs
after warm-up.

## Summation of 10,000,000 infusion increments of 0.1 mL

| Route | Error (ulp of exact sum) | ns / value |
|---|---:|---:|
| Java `for` loop (C2) | 1,383,191 | 1.20 |
| `DoubleStream.sum()` (compensated) | 0.5 | 3.38 |
| Kahan loop in Java | 0.5 | 3.04 |
| Vector API reduction (8 lanes) | 191,594 | 0.31 |
| JNI, C `double` | 1,383,191 | 0.89 |
| JNI, C `long double` (x87) | 748 | 1.35 |
| FFM, machine code SSE2 | 1,383,191 | 1.28 |
| FFM, machine code x87 | 748 | 1.38 |
| `BigDecimal` (exact) | 0 | 302 |

## One-pass variance vs condition number κ = mean² / variance (10⁵ values)

| κ | double | x87 80-bit | Welford | two-pass |
|---|---:|---:|---:|---:|
| 10⁰ | 4.9e-14 | 5.9e-17 | 1.4e-15 | 9.8e-15 |
| 10⁶ (temperature in mK) | 1.3e-08 | 1.7e-11 | 2.8e-14 | 1.2e-15 |
| 10¹² | 4.0e-02 | 1.1e-05 | 5.6e-12 | 1.3e-14 |
| 10¹⁶ (24 h timestamps in µs) | 6.0e+01 | 1.1e-01 | 2.3e-09 | 3.4e-13 |

## Interval enclosures of Cockcroft–Gault (400,000 patients, every 50th checked)

| Execution mode | Java operators | FpuDirect operations |
|---|---:|---:|
| Interpreter only | 100 % | 100 % |
| C1 only | 21.6 % | 100 % |
| Tiered C1 + C2 | 6.6 % | 100 % |

## Hidden faults revealed by the hardware flags

| Fault | Java result | Flag raised |
|---|---|---|
| height recorded as 0 in BMI | `Infinity` | divide by zero |
| 0 / 0 | `NaN` | invalid |
| 1e200 × 1e200 | `Infinity` | overflow |
| 1e-200 × 1e-200 | `0.0` | underflow |
| `Math.sqrt(-4)` | `NaN` | invalid |
| `Math.exp(1000)` | `Infinity` | overflow |
| same underflow between two constants | `0.0` | none (folded by `javac`) |

## Hardware transcendental instructions

| x | FSIN error (ulp) | `Math.sin` error (ulp) |
|---|---:|---:|
| π | 1.6e11 | 0.12 |
| 1000 π | 8.0e10 | 0.36 |
| 1e15 | 6.0e9 | 0.21 |
| 1.0 | 0.016 | 0.016 |

FSQRT followed by a store to `double` differed from `Math.sqrt` in 250 of
1,000,000 random arguments (double rounding).

## Cost of a call

| Path | ns / call |
|---|---:|
| `Math.abs` (intrinsic, no call) | 1.6 |
| FFM downcall, critical | 3.8 |
| JNI native method | 10.4 |
| FFM downcall, standard | 11.2 |
