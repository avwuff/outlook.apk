package android.content;
public class Context { public static final int MODE_PRIVATE = 0; public SharedPreferences prefs;
    public SharedPreferences getSharedPreferences(String n, int m) { return prefs; } }
