/** FpuJni: the classic route to native floating point code, through the Java Native Interface. */
public final class FpuJni {
    static { System.load(System.getProperty("fpu.jni", java.nio.file.Path.of("native/libfpujni.so").toAbsolutePath().toString())); }
    public static native double sum(double[] a);
    public static native double sumLongDouble(double[] a);
    public static native double nop(double x);
    public static native int getMxcsr();
    public static native void setMxcsr(int v);
}
