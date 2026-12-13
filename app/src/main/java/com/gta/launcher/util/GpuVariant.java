package com.gta.launcher.util;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Build;
import android.util.Log;

/**
 * b585 (13.12.2026): выбор варианта текстур texdb — ТОЧНО как у движка.
 *
 * Движок (libGame, RQ_Command_rqInit) выбирает формат по расширениям GL:
 *   1) GL_IMG_texture_compression_pvrtc          -> pvr  (вариант "PT")
 *   2) GL_EXT_texture_compression_dxt1 / s3tc,
 *      GL_AMD_compressed_ATC_texture             -> dxt  (вариант "A")
 *   3) иначе                                      -> etc  (вариант "M")
 *
 * Прежняя эвристика по Build.HARDWARE давала "PT" всем, у кого в ro.hardware
 * нет qcom/msm/mt/exynos/kirin/samsung (планшеты, кодовые имена SoC) — лаунчер
 * качал PVR-файлы на Adreno/Mali, а движок продолжал читать старые dxt/etc из
 * кеша; смесь старых и новых файлов роняла стриминг в RLEDecompress.
 */
public final class GpuVariant {
    private static String sCached = null;

    private GpuVariant() {}

    public static synchronized String detect() {
        if (sCached != null) return sCached;
        String ext = queryGlExtensions();
        if (ext != null) {
            if (ext.contains("GL_IMG_texture_compression_pvrtc")) sCached = "PT";
            else if (ext.contains("GL_EXT_texture_compression_dxt1")
                    || ext.contains("GL_EXT_texture_compression_s3tc")
                    || ext.contains("GL_AMD_compressed_ATC_texture")) sCached = "A";
            else sCached = "M";
            Log.d("GpuVariant", "GL extensions -> " + sCached);
            return sCached;
        }
        sCached = detectByHardware();
        Log.d("GpuVariant", "fallback Build.HARDWARE -> " + sCached);
        return sCached;
    }

    /** Запасной путь: старые слова в ro.hardware (+ SOC_MANUFACTURER на API 31+). */
    private static String detectByHardware() {
        String hw = Build.HARDWARE != null ? Build.HARDWARE.toLowerCase() : "";
        String soc = "";
        if (Build.VERSION.SDK_INT >= 31 && Build.SOC_MANUFACTURER != null)
            soc = Build.SOC_MANUFACTURER.toLowerCase();
        String s = hw + " " + soc;
        if (s.contains("qcom") || s.contains("msm") || s.contains("qualcomm")) return "A";
        if (s.contains("mt") || s.contains("mediatek") || s.contains("exynos")
                || s.contains("samsung") || s.contains("kirin") || s.contains("hisilicon")
                || s.contains("google") || s.contains("tensor")) return "M";
        return "PT";
    }

    /** Mini-EGL-контекст 1x1 и строка GL_EXTENSIONS; null, если контекст не создался. */
    private static String queryGlExtensions() {
        EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
        EGLContext ctx = EGL14.EGL_NO_CONTEXT;
        EGLSurface surf = EGL14.EGL_NO_SURFACE;
        try {
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (dpy == EGL14.EGL_NO_DISPLAY) return null;
            int[] ver = new int[2];
            if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) return null;

            int[] cfgAttrs = {
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_RED_SIZE, 5,
                    EGL14.EGL_GREEN_SIZE, 6,
                    EGL14.EGL_BLUE_SIZE, 5,
                    EGL14.EGL_NONE
            };
            EGLConfig[] cfg = new EGLConfig[1];
            int[] n = new int[1];
            if (!EGL14.eglChooseConfig(dpy, cfgAttrs, 0, cfg, 0, 1, n, 0) || n[0] == 0)
                return null;

            int[] ctxAttrs = { EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE };
            ctx = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT, ctxAttrs, 0);
            if (ctx == EGL14.EGL_NO_CONTEXT) return null;

            int[] surfAttrs = { EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE };
            surf = EGL14.eglCreatePbufferSurface(dpy, cfg[0], surfAttrs, 0);
            if (surf == EGL14.EGL_NO_SURFACE) return null;

            if (!EGL14.eglMakeCurrent(dpy, surf, surf, ctx)) return null;
            String renderer = GLES20.glGetString(GLES20.GL_RENDERER);
            String ext = GLES20.glGetString(GLES20.GL_EXTENSIONS);
            Log.d("GpuVariant", "renderer=" + renderer);
            return ext;
        } catch (Throwable t) {
            Log.w("GpuVariant", "EGL query failed: " + t);
            return null;
        } finally {
            try {
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT);
                if (surf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, surf);
                if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx);
                if (dpy != EGL14.EGL_NO_DISPLAY) EGL14.eglTerminate(dpy);
            } catch (Throwable ignored) {
            }
        }
    }
}
