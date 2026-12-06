# Paper artifact (frozen)

This directory contains the code **exactly as used** for the paper

> C. B. Ndeekor and N. K. Ugwumba. *Direct Access to the Floating Point Unit
> from Java: Machine Code Execution through the Foreign Function and Memory
> API, JIT Compiler Hazards and a Medical Data Processing Case Study.*
> University of Port Harcourt, 2026.

It targets **Java 21**, where the Foreign Function and Memory API is a preview
feature (`Linker.Option.isTrivial()` was renamed `critical()` in Java 22). It
is kept unchanged so the published numbers can be reproduced; new code should
use the library in `src/main/java`.

| Path | Content |
|---|---|
| `src/FpuDirect.java` | the original loader (RWX page, Java 21 preview API) |
| `src/FpuJni.java`, `native/fpujni.c` | JNI comparison, including inline-assembly MXCSR access |
| `src/ExperimentsJava.java` | experiments J1 to J6 (summation, variance, rounding, flags, FSIN, call cost) |
| `src/IntervalJitCheck.java` | interval enclosure under interpreter, C1 and C2 |
| `src/FlagMonitor.java` | batch flag monitoring case study |
| `kernels.json` | the 12 routines used by the paper |
| `results/` | raw CSV output as reported in the paper |

## Reproduce

Linux x86-64, JDK 21 and GCC:

```bash
cd paper
./run.sh          # about one minute; writes results/*.csv
```

Timings will differ between machines; accuracy results are deterministic.
`sin_reference.csv` holds 300-bit reference values of sin(x) computed with
mpmath (see the companion Python repository).
