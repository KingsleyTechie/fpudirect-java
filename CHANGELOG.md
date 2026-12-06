# Changelog

All notable changes to this project are documented in this file. The format
follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the
project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.0.0] - 2026-12-06

### Added
- `Fpu`: IEEE 754 exception flags (MXCSR and x87 status word), rounding-mode
  control with `RoundingScope`, opaque `add`/`sub`/`mul`/`div`/`sqrt`, x87
  extended-precision `x87Sum` and `x87Variance`, raw register access.
- `Interval`: outward-rounded interval arithmetic that remains valid after
  C1/C2 JIT compilation.
- 22 machine-code routines in `asm/` with SHA-256-pinned bytes, loaded into a
  write-xor-execute mapping.
- VEX-encoded (AVX) variants of the scalar routines, selected with
  `CPUID`/`XGETBV`, removing a ~20x SSE/AVX transition penalty.
- Examples, design notes, measured results and the frozen paper artifact.

## Roadmap

- AArch64 support (FPCR/FPSR rounding and flags; no extended precision).
- macOS x86-64 (different `mmap` flags; hardened-runtime JIT entitlement).
- Windows x64 (Microsoft calling convention; `VirtualAlloc`/`VirtualProtect`).
- JMH benchmark module.
- Publication to Maven Central.

[Unreleased]: https://github.com/KingsleyTechie/fpudirect-java/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/KingsleyTechie/fpudirect-java/releases/tag/v1.0.0
