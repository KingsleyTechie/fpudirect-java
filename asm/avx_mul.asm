; SPDX-License-Identifier: MIT
;
; double avx_mul(double a, double b)
;
; VEX-encoded twin of sse_mul. Selected at load time on CPUs with AVX: calling
; legacy-SSE code from JIT-compiled Java, which uses VEX/EVEX instructions,
; incurs an SSE/AVX state-transition penalty (measured at ~20x on AVX-512 parts).

BITS 64

        vmulsd  xmm0, xmm0, xmm1
        ret
