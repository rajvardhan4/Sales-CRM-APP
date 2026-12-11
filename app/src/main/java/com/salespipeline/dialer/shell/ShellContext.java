// Adapted from scrcpy (https://github.com/Genymobile/scrcpy), server/src/main/java/com/genymobile/scrcpy.
// Copyright (C) 2018 Genymobile, Copyright (C) 2018-2026 Romain Vimont. Licensed under the Apache License, Version 2.0:
// http://www.apache.org/licenses/LICENSE-2.0 . Changed: only the parts needed to record audio are kept.
package com.salespipeline.dialer.shell;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Application;
import android.app.Instrumentation;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.Process;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;

/** A context for a program started from the phone's shell: it says "I am com.android.shell", which is true. */
@SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi"})
public final class ShellContext extends ContextWrapper {
    public static final String PACKAGE = "com.android.shell";

    private static final Class<?> THREAD_CLASS;
    private static final Object THREAD;
    private static ShellContext instance;

    static {
        try {
            THREAD_CLASS = Class.forName("android.app.ActivityThread");
            Constructor<?> constructor = THREAD_CLASS.getDeclaredConstructor();
            constructor.setAccessible(true);
            THREAD = constructor.newInstance();
            set(THREAD_CLASS, THREAD, "sCurrentActivityThread", THREAD);
            set(THREAD_CLASS, THREAD, "mSystemThread", true);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private ShellContext(Context base) {
        super(base);
    }

    public static synchronized ShellContext get() {
        if (instance == null) instance = new ShellContext(systemContext());
        return instance;
    }

    /** Call once at start. Some makers' Android versions need these fields before audio can be opened. */
    public static void prepare() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            quietly(() -> {
                Constructor<?> c = Class.forName("android.app.ConfigurationController")
                        .getDeclaredConstructor(Class.forName("android.app.ActivityThreadInternal"));
                c.setAccessible(true);
                set(THREAD_CLASS, THREAD, "mConfigurationController", c.newInstance(THREAD));
            });
        }
        quietly(() -> {
            Class<?> bindClass = Class.forName("android.app.ActivityThread$AppBindData");
            Constructor<?> c = bindClass.getDeclaredConstructor();
            c.setAccessible(true);
            Object bind = c.newInstance();
            ApplicationInfo info = new ApplicationInfo();
            info.packageName = PACKAGE;
            set(bindClass, bind, "appInfo", info);
            set(THREAD_CLASS, THREAD, "mBoundApplication", bind);
        });
        quietly(() -> set(THREAD_CLASS, THREAD, "mInitialApplication", Instrumentation.newApplication(Application.class, get())));
    }

    @Override public String getPackageName() { return PACKAGE; }

    @Override public String getOpPackageName() { return PACKAGE; }

    @Override public Context getApplicationContext() { return this; }

    @TargetApi(Build.VERSION_CODES.S)
    @Override public AttributionSource getAttributionSource() {
        return new AttributionSource.Builder(Process.SHELL_UID).setPackageName(PACKAGE).build();
    }

    @SuppressWarnings("unused") public int getDeviceId() { return 0; }

    private static Context systemContext() {
        try {
            return (Context) THREAD_CLASS.getDeclaredMethod("getSystemContext").invoke(THREAD);
        } catch (Throwable e) {
            System.err.println("no system context: " + e);
            return null;
        }
    }

    private static void set(Class<?> type, Object target, String field, Object value) throws ReflectiveOperationException {
        Field f = type.getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }

    private interface Step { void run() throws Throwable; }

    private static void quietly(Step step) {
        try {
            step.run();
        } catch (Throwable e) {
            System.err.println("skipped a workaround: " + e);
        }
    }
}
