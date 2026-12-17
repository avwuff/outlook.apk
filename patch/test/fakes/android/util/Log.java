package android.util;
public class Log { public static int errors; public static int e(String t, String m) { errors++; System.out.println("LOG " + m); return 0; }
    public static int e(String t, String m, Throwable x) { errors++; x.printStackTrace(System.out); return 0; } }
