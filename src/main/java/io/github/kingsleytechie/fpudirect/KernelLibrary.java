/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Clement Barisua Ndeekor and Nnaemeka Kingsley Ugwumba
 */
package io.github.kingsleytechie.fpudirect;

import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Loads the machine-code routines and binds them as method handles.
 *
 * <p>Loading follows a write-xor-execute discipline: the routines are copied
 * into an anonymous private mapping that is readable and writable, after which
 * {@code mprotect} makes the whole mapping read-only and executable. At no
 * point is the memory both writable and executable. Every routine is checked
 * against the SHA-256 digest recorded by {@code asm/build.sh} before it is
 * copied.
 */
final class KernelLibrary {

    static final ValueLayout.OfDouble D = ValueLayout.JAVA_DOUBLE;
    static final ValueLayout.OfLong J = ValueLayout.JAVA_LONG;
    static final ValueLayout.OfInt I = ValueLayout.JAVA_INT;
    static final java.lang.foreign.AddressLayout P = ValueLayout.ADDRESS;

    private static final String RESOURCE = "kernels.properties";
    private static final int ALIGN = 64;

    private static final int PROT_READ = 0x1, PROT_WRITE = 0x2, PROT_EXEC = 0x4;
    private static final int MAP_PRIVATE = 0x02, MAP_ANONYMOUS = 0x20;

    /** Signatures of all routines, keyed by name. */
    static final Map<String, FunctionDescriptor> SIGNATURES = Map.ofEntries(
            Map.entry("x87_sum", FunctionDescriptor.of(D, P, J)),
            Map.entry("x87_var", FunctionDescriptor.of(D, P, J)),
            Map.entry("sse_sum", FunctionDescriptor.of(D, P, J)),
            Map.entry("x87_fsin", FunctionDescriptor.of(D, D)),
            Map.entry("x87_fsqrt", FunctionDescriptor.of(D, D)),
            Map.entry("sse_add", FunctionDescriptor.of(D, D, D)),
            Map.entry("sse_sub", FunctionDescriptor.of(D, D, D)),
            Map.entry("sse_mul", FunctionDescriptor.of(D, D, D)),
            Map.entry("sse_div", FunctionDescriptor.of(D, D, D)),
            Map.entry("sse_sqrt", FunctionDescriptor.of(D, D)),
            Map.entry("avx_sum", FunctionDescriptor.of(D, P, J)),
            Map.entry("avx_add", FunctionDescriptor.of(D, D, D)),
            Map.entry("avx_sub", FunctionDescriptor.of(D, D, D)),
            Map.entry("avx_mul", FunctionDescriptor.of(D, D, D)),
            Map.entry("avx_div", FunctionDescriptor.of(D, D, D)),
            Map.entry("avx_sqrt", FunctionDescriptor.of(D, D)),
            Map.entry("has_avx", FunctionDescriptor.of(I)),
            Map.entry("get_mxcsr", FunctionDescriptor.of(I)),
            Map.entry("set_mxcsr", FunctionDescriptor.ofVoid(I)),
            Map.entry("x87_status", FunctionDescriptor.of(I)),
            Map.entry("x87_clear", FunctionDescriptor.ofVoid()),
            Map.entry("nop_ret", FunctionDescriptor.of(D, D)));

    private final Map<String, MethodHandle> handles;
    private final boolean avx;

    private KernelLibrary(Map<String, MethodHandle> handles) throws Throwable {
        this.handles = handles;
        this.avx = (int) handles.get("has_avx").invokeExact() == 1;
    }

    /** True if the processor and OS support AVX, in which case VEX-encoded routines are used. */
    boolean avx() {
        return avx;
    }

    /**
     * Returns the routine for a scalar operation, choosing the VEX-encoded
     * {@code avx_} variant when AVX is available. JIT-compiled Java uses
     * VEX/EVEX instructions; calling legacy-SSE code from it triggers an
     * SSE/AVX state-transition penalty that was measured at about 20 times the
     * cost of the call itself.
     */
    MethodHandle scalar(String op) {
        return handle((avx ? "avx_" : "sse_") + op);
    }

    MethodHandle handle(String name) {
        MethodHandle h = handles.get(name);
        if (h == null) {
            throw new IllegalStateException("missing routine: " + name);
        }
        return h;
    }

    /** Returns true if the current JVM runs on a platform the routines support. */
    static boolean platformSupported() {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return (arch.equals("amd64") || arch.equals("x86_64")) && os.contains("linux");
    }

    static KernelLibrary load() {
        if (!platformSupported()) {
            throw new UnsupportedPlatformException("FpuDirect requires Linux on x86-64; found "
                    + System.getProperty("os.name") + " on " + System.getProperty("os.arch"), null);
        }
        try {
            return map(parse(readResource()));
        } catch (UnsupportedPlatformException e) {
            throw e;
        } catch (Throwable t) {
            throw new UnsupportedPlatformException("could not load FpuDirect routines: " + t.getMessage(), t);
        }
    }

    private static Properties readResource() throws IOException {
        try (InputStream in = KernelLibrary.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IOException("resource not found: " + RESOURCE);
            }
            Properties p = new Properties();
            p.load(in);
            return p;
        }
    }

    /**
     * Decodes and verifies the kernel table. Package-private for testing.
     *
     * @throws SecurityException if a routine does not match its recorded digest
     */
    static Map<String, byte[]> parse(Properties table) {
        Map<String, byte[]> code = new LinkedHashMap<>();
        for (String name : SIGNATURES.keySet()) {
            String hex = table.getProperty(name + ".code");
            String sha = table.getProperty(name + ".sha256");
            if (hex == null || sha == null) {
                throw new IllegalStateException("kernel table has no entry for " + name);
            }
            byte[] bytes = HexFormat.of().parseHex(hex.strip());
            if (!HexFormat.of().formatHex(sha256(bytes)).equals(sha.strip().toLowerCase(Locale.ROOT))) {
                throw new SecurityException("digest mismatch for routine " + name);
            }
            code.put(name, bytes);
        }
        return code;
    }

    private static byte[] sha256(byte[] b) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(b);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static KernelLibrary map(Map<String, byte[]> code) throws Throwable {
        Linker linker = Linker.nativeLinker();
        SymbolLookup libc = linker.defaultLookup();
        MethodHandle mmap = linker.downcallHandle(libc.find("mmap").orElseThrow(),
                FunctionDescriptor.of(P, P, J, I, I, I, J));
        MethodHandle mprotect = linker.downcallHandle(libc.find("mprotect").orElseThrow(),
                FunctionDescriptor.of(I, P, J, I));
        MethodHandle pageSize = linker.downcallHandle(libc.find("getpagesize").orElseThrow(),
                FunctionDescriptor.of(I));

        long total = 0;
        for (byte[] b : code.values()) {
            total += align(b.length, ALIGN);
        }
        long page = (int) pageSize.invokeExact();
        long size = align(total, page);

        MemorySegment base = (MemorySegment) mmap.invokeExact(MemorySegment.NULL, size,
                PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0L);
        if (base.address() == -1L || base.address() == 0L) {
            throw new IllegalStateException("mmap failed");
        }
        MemorySegment region = base.reinterpret(size);

        Map<String, Long> offsets = new LinkedHashMap<>();
        long off = 0;
        for (Map.Entry<String, byte[]> e : code.entrySet()) {
            MemorySegment.copy(MemorySegment.ofArray(e.getValue()), 0, region, off, e.getValue().length);
            offsets.put(e.getKey(), off);
            off += align(e.getValue().length, ALIGN);
        }

        int rc = (int) mprotect.invokeExact(region, size, PROT_READ | PROT_EXEC);
        if (rc != 0) {
            throw new IllegalStateException("mprotect(PROT_READ|PROT_EXEC) failed");
        }

        // The routines are leaf functions: no system calls, no blocking, no upcalls.
        // That makes the critical (trivial) call path safe and keeps a call under 5 ns.
        Linker.Option critical = Linker.Option.critical(false);
        Map<String, MethodHandle> handles = new LinkedHashMap<>();
        for (Map.Entry<String, Long> e : offsets.entrySet()) {
            MemorySegment entry = region.asSlice(e.getValue());
            handles.put(e.getKey(), linker.downcallHandle(entry, SIGNATURES.get(e.getKey()), critical));
        }
        // The mapping is never unmapped: it lives as long as the JVM, like a loaded class.
        return new KernelLibrary(Map.copyOf(handles));
    }

    private static long align(long n, long a) {
        return (n + a - 1) / a * a;
    }
}
