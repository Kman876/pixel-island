package android.service.notification;

import android.os.Bundle;
import android.os.UserHandle;

/** Stub of the @SystemApi class; real one is on the device bootclasspath. */
public final class Adjustment {
    public static final String KEY_IMPORTANCE = "key_importance";

    public Adjustment(String pkg, String key, Bundle signals,
                      CharSequence explanation, UserHandle user) {
        throw new RuntimeException("stub");
    }
}
