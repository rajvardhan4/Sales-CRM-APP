// Adapted from scrcpy (https://github.com/Genymobile/scrcpy), server/src/main/java/com/genymobile/scrcpy.
// Copyright (C) 2018 Genymobile, Copyright (C) 2018-2026 Romain Vimont. Licensed under the Apache License, Version 2.0:
// http://www.apache.org/licenses/LICENSE-2.0 . Changed: only the parts needed to record audio are kept.
package com.salespipeline.dialer.shell;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.content.AttributionSource;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.os.Build;
import android.os.Looper;
import android.os.Parcel;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Field;

/** Opens an AudioRecord for a given source as the phone's shell user. */
@TargetApi(Build.VERSION_CODES.S)
@SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "MissingPermission", "WrongConstant"})
public final class ShellAudioRecord {
    private ShellAudioRecord() {}

    public static AudioRecord open(int source, int rate, int channels) throws Exception {
        int config = channels == 2 ? AudioFormat.CHANNEL_IN_STEREO : AudioFormat.CHANNEL_IN_MONO;
        int min = AudioRecord.getMinBufferSize(rate, config, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) throw new IllegalStateException("format not supported");
        int size = min * 8;
        try {
            return new AudioRecord.Builder()
                    .setContext(ShellContext.get())
                    .setAudioSource(source)
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(config).build())
                    .setBufferSizeInBytes(size)
                    .build();
        } catch (NullPointerException e) {
            // Vivo changed the constructor so that it needs a real app around it (scrcpy issue 3805).
            return openByHand(source, rate, channels, config, size);
        }
    }

    private static AudioRecord openByHand(int source, int rate, int channels, int config, int size) throws Exception {
        Constructor<AudioRecord> constructor = AudioRecord.class.getDeclaredConstructor(long.class);
        constructor.setAccessible(true);
        AudioRecord record = constructor.newInstance(0L);
        set(record, "mRecordingState", AudioRecord.RECORDSTATE_STOPPED);
        Looper looper = Looper.myLooper() != null ? Looper.myLooper() : Looper.getMainLooper();
        set(record, "mInitializationLooper", looper);

        AudioAttributes.Builder attributesBuilder = new AudioAttributes.Builder();
        AudioAttributes.Builder.class.getMethod("setInternalCapturePreset", int.class).invoke(attributesBuilder, source);
        AudioAttributes attributes = attributesBuilder.build();
        set(record, "mAudioAttributes", attributes);
        call(record, "audioParamCheck", new Class<?>[]{int.class, int.class, int.class}, source, rate, AudioFormat.ENCODING_PCM_16BIT);
        set(record, "mChannelCount", channels);
        set(record, "mChannelMask", config);
        call(record, "audioBuffSizeCheck", new Class<?>[]{int.class}, size);

        int[] rates = {rate};
        int[] session = {AudioManager.AUDIO_SESSION_ID_GENERATE};
        AttributionSource who = ShellContext.get().getAttributionSource();
        Method asParcel = AttributionSource.class.getDeclaredMethod("asScopedParcelState");
        asParcel.setAccessible(true);
        int result;
        try (AutoCloseable state = (AutoCloseable) asParcel.invoke(who)) {
            Parcel parcel = (Parcel) state.getClass().getDeclaredMethod("getParcel").invoke(state);
            Object self = new WeakReference<>(record);
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                result = (int) call(record, "native_setup", new Class<?>[]{Object.class, Object.class, int[].class, int.class, int.class, int.class,
                        int.class, int[].class, Parcel.class, long.class, int.class},
                        self, attributes, rates, config, 0, record.getAudioFormat(), size, session, parcel, 0L, 0);
            } else {
                result = (int) call(record, "native_setup", new Class<?>[]{Object.class, Object.class, int[].class, int.class, int.class, int.class,
                        int.class, int[].class, Parcel.class, long.class, int.class, int.class},
                        self, attributes, rates, config, 0, record.getAudioFormat(), size, session, parcel, 0L, 0, 0);
            }
        }
        if (result != AudioRecord.SUCCESS) throw new IllegalStateException("audio error " + result);
        set(record, "mSampleRate", rates[0]);
        set(record, "mSessionId", session[0]);
        set(record, "mState", AudioRecord.STATE_INITIALIZED);
        return record;
    }

    private static void set(AudioRecord record, String field, Object value) throws ReflectiveOperationException {
        Field f = AudioRecord.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(record, value);
    }

    private static Object call(AudioRecord record, String name, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        Method m = AudioRecord.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(record, args);
    }
}
