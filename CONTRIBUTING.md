# Contributing

Thank you for considering a contribution. FpuDirect executes hand-written
machine code inside the JVM, so the bar for changes is deliberately high:
every change must be reviewable, tested and explained.

## Ground rules

- Open an issue before starting non-trivial work, so the design can be agreed first.
- Keep pull requests focused: one logical change per PR.
- All code must build with `mvn verify` (warnings are errors) and pass CI.
- New behaviour needs tests. Numerical claims need a test that checks them
  against exact arithmetic (`BigDecimal`), not against another floating point result.

## Changing or adding a machine-code routine

1. Edit or add `asm/<name>.asm`. Follow the existing style: SPDX header, a
   comment block stating the C signature, the ABI registers used, what is
   clobbered, and any accuracy caveat. Leaf functions only; use the red zone,
   never call out, never make system calls.
2. Run `asm/build.sh` (needs NASM 2.15 or later). Commit the regenerated
   `kernels.properties` together with the `.asm` change. CI rebuilds the table
   and fails if they differ.
3. Register the signature in `KernelLibrary.SIGNATURES`.
4. If the routine touches XMM registers and is called per value, provide a
   VEX-encoded `avx_` twin (see `docs/design.md`, "SSE/AVX transitions").
5. Add tests, including the behaviour under every `RoundingMode`.

## Development setup

```bash
# JDK 22 or later, Maven 3.9+, NASM (only to change routines)
mvn verify
java --enable-native-access=ALL-UNNAMED -cp target/classes examples/BoundedClearance.java
```

## Commit messages

Use the imperative mood and explain *why* in the body when it is not obvious:

```
Bind VEX-encoded scalar routines on AVX processors

Calling legacy-SSE code from C2-compiled code costs an SSE/AVX state
transition. Measured 1.4 µs vs 65 ns per interval multiplication.
```

## Code of conduct

This project follows the [Code of Conduct](CODE_OF_CONDUCT.md).
