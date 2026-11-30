package dev.walkman.zx507.modes;

import java.lang.reflect.Method;

/** android.os.SystemProperties: a hidden API, open to platform-signed apps. */
final class Props {
    private static Method sGet;
    private static Method sSet;

    private Props() {}

    static String get(String key) {
        try {
            if (sGet == null) {
                sGet = Class.forName("android.os.SystemProperties")
                        .getMethod("get", String.class, String.class);
            }
            return (String) sGet.invoke(null, key, "");
        } catch (ReflectiveOperationException e) {
            return "";
        }
    }

    static void set(String key, String value) {
        try {
            if (sSet == null) {
                sSet = Class.forName("android.os.SystemProperties")
                        .getMethod("set", String.class, String.class);
            }
            sSet.invoke(null, key, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("setprop " + key, e);
        }
    }
}
