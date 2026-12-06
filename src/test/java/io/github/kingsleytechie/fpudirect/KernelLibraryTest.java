/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Clement Barisua Ndeekor and Nnaemeka Kingsley Ugwumba
 */
package io.github.kingsleytechie.fpudirect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

import java.lang.invoke.MethodHandle;
import java.util.Random;

import org.junit.jupiter.api.Test;

class KernelLibraryTest {

    private static Properties table() throws IOException {
        Properties p = new Properties();
        try (InputStream in = KernelLibrary.class.getResourceAsStream("kernels.properties")) {
            p.load(in);
        }
        return p;
    }

    @Test
    void everyRoutineHasCodeAndAValidDigest() throws IOException {
        assertEquals(KernelLibrary.SIGNATURES.size(), KernelLibrary.parse(table()).size());
    }

    @Test
    void tamperedCodeIsRefused() throws IOException {
        Properties p = table();
        String code = p.getProperty("sse_add.code");
        p.setProperty("sse_add.code", code.replace("58", "5c"));   // ADDSD -> SUBSD
        assertThrows(SecurityException.class, () -> KernelLibrary.parse(p));
    }

    @Test
    void missingRoutineIsReported() throws IOException {
        Properties p = table();
        p.remove("x87_sum.code");
        assertThrows(IllegalStateException.class, () -> KernelLibrary.parse(p));
    }

    @Test
    void sseAndAvxVariantsAgreeBitForBitInEveryRoundingMode() throws Throwable {
        assumeTrue(Fpu.isSupported(), "requires Linux on x86-64");
        KernelLibrary lib = KernelLibrary.load();
        assumeTrue(lib.avx(), "requires AVX");
        Random r = new Random(3);
        for (String op : new String[] {"add", "sub", "mul", "div"}) {
            MethodHandle sse = lib.handle("sse_" + op);
            MethodHandle avx = lib.handle("avx_" + op);
            for (RoundingMode m : RoundingMode.values()) {
                try (var _ = Fpu.withRoundingMode(m)) {
                    for (int i = 0; i < 2_000; i++) {
                        double a = r.nextGaussian() * 1e3;
                        double b = r.nextGaussian() * 1e-3;
                        assertEquals((double) sse.invokeExact(a, b), (double) avx.invokeExact(a, b));
                    }
                }
            }
        }
    }
}
