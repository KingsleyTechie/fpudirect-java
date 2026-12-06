import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.*;
import java.util.*;

/**
 * FpuDirect: direct access to the x86-64 floating point hardware from Java.
 *
 * Pre-assembled machine code (../asm/*.asm, hex in kernels.json) is copied into
 * a page obtained from the operating system with mmap(PROT_READ|PROT_WRITE|PROT_EXEC)
 * and each routine is bound as a MethodHandle with the Foreign Function and Memory
 * (FFM) API. No C compiler and no JNI code are needed. Linux, x86-64, Java 21
 * (compile and run with --enable-preview) or Java 22 and later.
 */
public final class FpuDirect {
    private static final Linker LINKER = Linker.nativeLinker();
    private static final Arena ARENA = Arena.global();
    private static final Map<String, MethodHandle> H = new HashMap<>();

    static final ValueLayout.OfDouble D = ValueLayout.JAVA_DOUBLE;
    static final ValueLayout.OfLong J = ValueLayout.JAVA_LONG;
    static final ValueLayout.OfInt I = ValueLayout.JAVA_INT;
    static final AddressLayout P = ValueLayout.ADDRESS;

    public static final int ROUND_NEAREST = 0, ROUND_DOWN = 1, ROUND_UP = 2, ROUND_ZERO = 3;
    public static final String[] FLAG_NAMES = {"invalid", "denormal", "divide by zero", "overflow", "underflow", "inexact"};

    static {
        try {
            String json = Files.readString(Path.of(System.getProperty("fpu.kernels", "kernels.json")));
            Map<String, byte[]> code = new LinkedHashMap<>();
            var m = java.util.regex.Pattern.compile("\"(\\w+)\":\\s*\"([0-9a-f]+)\"").matcher(json);
            while (m.find()) code.put(m.group(1), HexFormat.of().parseHex(m.group(2)));

            MethodHandle mmap = LINKER.downcallHandle(LINKER.defaultLookup().find("mmap").orElseThrow(),
                    FunctionDescriptor.of(P, P, J, I, I, I, J));
            long size = 4096;
            int PROT_RWX = 1 | 2 | 4, MAP_PRIVATE_ANON = 0x02 | 0x20;
            MemorySegment page = ((MemorySegment) mmap.invokeExact(MemorySegment.NULL, size, PROT_RWX, MAP_PRIVATE_ANON, -1, 0L)).reinterpret(size);

            Map<String, FunctionDescriptor> sig = Map.ofEntries(
                    Map.entry("x87_sum", FunctionDescriptor.of(D, P, J)), Map.entry("sse_sum", FunctionDescriptor.of(D, P, J)),
                    Map.entry("x87_var", FunctionDescriptor.of(D, P, J)), Map.entry("x87_fsin", FunctionDescriptor.of(D, D)),
                    Map.entry("x87_fsqrt", FunctionDescriptor.of(D, D)), Map.entry("sse_div", FunctionDescriptor.of(D, D, D)),
                    Map.entry("sse_mul", FunctionDescriptor.of(D, D, D)), Map.entry("get_mxcsr", FunctionDescriptor.of(I)),
                    Map.entry("set_mxcsr", FunctionDescriptor.ofVoid(I)), Map.entry("nop_ret", FunctionDescriptor.of(D, D)),
                    Map.entry("x87_status", FunctionDescriptor.of(I)), Map.entry("x87_clear", FunctionDescriptor.ofVoid()));
            long off = 0;
            for (var e : code.entrySet()) {
                MemorySegment.copy(MemorySegment.ofArray(e.getValue()), 0, page, off, e.getValue().length);
                // isTrivial() (renamed critical() in Java 22) skips the thread state transition: allowed because
                // these routines are short, never block and never call back into Java
                H.put(e.getKey(), LINKER.downcallHandle(page.asSlice(off), sig.get(e.getKey()), Linker.Option.isTrivial()));
                H.put(e.getKey() + "_std", LINKER.downcallHandle(page.asSlice(off), sig.get(e.getKey())));
                off += (e.getValue().length + 63) / 64 * 64;
            }
        } catch (Throwable t) { throw new ExceptionInInitializerError(t); }
    }

    private FpuDirect() {}

    private static final MethodHandle X87_SUM = H.get("x87_sum"), SSE_SUM = H.get("sse_sum"), X87_VAR = H.get("x87_var"),
            FSIN = H.get("x87_fsin"), FSQRT = H.get("x87_fsqrt"), DIV = H.get("sse_div"), MUL = H.get("sse_mul"),
            GET = H.get("get_mxcsr"), SET = H.get("set_mxcsr"), NOP = H.get("nop_ret"), XST = H.get("x87_status"), XCL = H.get("x87_clear");

    /** Copies a Java array into native memory, where the machine code can read it. */
    public static MemorySegment offHeap(double[] a) {
        MemorySegment s = ARENA.allocate(D.byteSize() * a.length, 64);
        MemorySegment.copy(a, 0, s, D, 0, a.length);
        return s;
    }

    public static double x87Sum(MemorySegment a, long n) { try { return (double) X87_SUM.invokeExact(a, n); } catch (Throwable t) { throw new RuntimeException(t); } }
    public static double sseSum(MemorySegment a, long n) { try { return (double) SSE_SUM.invokeExact(a, n); } catch (Throwable t) { throw new RuntimeException(t); } }
    public static double x87Var(MemorySegment a, long n) { try { return (double) X87_VAR.invokeExact(a, n); } catch (Throwable t) { throw new RuntimeException(t); } }
    public static double fsin(double x) { try { return (double) FSIN.invokeExact(x); } catch (Throwable t) { throw new RuntimeException(t); } }
    public static double fsqrt(double x) { try { return (double) FSQRT.invokeExact(x); } catch (Throwable t) { throw new RuntimeException(t); } }
    public static double div(double a, double b) { try { return (double) DIV.invokeExact(a, b); } catch (Throwable t) { throw new RuntimeException(t); } }
    public static double mul(double a, double b) { try { return (double) MUL.invokeExact(a, b); } catch (Throwable t) { throw new RuntimeException(t); } }
    private static final MethodHandle NOP_STD = H.get("nop_ret_std");
    /** Same as nop() but through a standard (non trivial) downcall, to measure the transition cost. */
    public static double nopStandard(double x) { try { return (double) NOP_STD.invokeExact(x); } catch (Throwable t) { throw new RuntimeException(t); } }
    public static double nop(double x) { try { return (double) NOP.invokeExact(x); } catch (Throwable t) { throw new RuntimeException(t); } }
    public static int getMxcsr() { try { return (int) GET.invokeExact(); } catch (Throwable t) { throw new RuntimeException(t); } }
    public static void setMxcsr(int v) { try { SET.invokeExact(v); } catch (Throwable t) { throw new RuntimeException(t); } }
    public static int x87Status() { try { return (int) XST.invokeExact(); } catch (Throwable t) { throw new RuntimeException(t); } }
    public static void x87Clear() { try { XCL.invokeExact(); } catch (Throwable t) { throw new RuntimeException(t); } }

    public static int roundingMode() { return (getMxcsr() >>> 13) & 3; }
    public static void setRounding(int mode) { setMxcsr((getMxcsr() & ~(3 << 13)) | (mode << 13)); }
    public static void clearFlags() { setMxcsr(getMxcsr() & ~0x3F); x87Clear(); }

    /** Exception flags raised since the last clearFlags(), from MXCSR and the x87 status word. */
    public static List<String> raisedFlags() {
        List<String> out = new ArrayList<>();
        int v = getMxcsr() & 0x3F, w = x87Status() & 0x3F;
        for (int b = 0; b < 6; b++) if ((v & (1 << b)) != 0) out.add(FLAG_NAMES[b]);
        for (int b = 0; b < 6; b++) if ((w & (1 << b)) != 0) out.add(FLAG_NAMES[b] + " (x87)");
        return out;
    }
}
