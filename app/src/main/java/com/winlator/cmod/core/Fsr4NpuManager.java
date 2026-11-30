package com.winlator.cmod.core;

import android.app.ActivityManager;
import android.content.Context;
import android.content.res.AssetManager;
import android.os.Environment;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Stages and configures Winlator Ludashi's FSR 4.1.1 (Hexagon HTP v81 NPU) stack:
 *  1. Installs libVkLayer_winlator_fsr4_npu.so + VK_LAYER_WINLATOR_fsr4_npu.json into imagefs.
 *  2. Stages Windows x86_64 bridge DLLs (FidelityFX API 2.0 Vulkan/DX12 + OptiScaler-style
 *     nvngx.dll / _nvngx.dll + nvapi64.dll) into the Wine container's system32 directory.
 *  3. Resolves proprietary QNN HTP v81 runtime libraries & FSR 4.1.1 graphs/SPIR-V shaders
 *     from EITHER a user runtime folder (/sdcard/Download/fsr4_npu, /sdcard/Winlator/fsr4_npu,
 *     or app external files) OR optional APK-bundled assets (assets/fsr4/), syncing them into
 *     app-private filesDir/fsr4/ so dlopen() and FastRPC ADSP loading satisfy SELinux.
 *  4. Populates environment variables (VK_INSTANCE_LAYERS, WINLATOR_FSR4_*, ADSP_LIBRARY_PATH,
 *     LD_LIBRARY_PATH, VKD3D_SHADER_MODEL, PROTON_ENABLE_NVAPI, DXVK_CONFIG, WINEDLLOVERRIDES).
 */
public final class Fsr4NpuManager {
    private static final String TAG = "Fsr4NpuManager";

    public static final String MODE_OFF       = "off";
    public static final String MODE_XESS_FSR  = "xess_fsr";
    public static final String MODE_AUTO      = "auto";
    public static final String MODE_NATIVE    = "native";
    public static final String MODE_DLSS      = "dlss";
    public static final String MODE_ULTRAPERF = "ultraperf";

    public static final String POWER_TURBO    = "turbo";
    public static final String POWER_BURST    = "burst";
    public static final String POWER_BALANCED = "balanced";
    public static final String POWER_LOW      = "low";

    public static final String BACKEND_FSR3_GPU        = "fsr3_gpu";
    public static final String BACKEND_XESS3_GPU       = "xess3_gpu";
    public static final String BACKEND_FSR4_0_NPU      = "fsr4_0_npu";
    public static final String BACKEND_FSR4_1_LITE_NPU = "fsr4_1_lite_npu";
    public static final String BACKEND_FSR4_1_FULL_NPU = "fsr4_1_full_npu";
    public static final String BACKEND_FSR4_1_LITE_GPU = "fsr4_1_lite_gpu";
    public static final String BACKEND_FSR4_1_FULL_GPU = "fsr4_1_full_gpu";

    // Legacy aliases
    public static final String ENGINE_FSR4_NPU = BACKEND_FSR4_0_NPU;
    public static final String ENGINE_FSR3_GPU = BACKEND_FSR3_GPU;

    public static final String SYNC_ASYNC = "async";
    public static final String SYNC_SYNC  = "sync";
    public static final int DEFAULT_SHARPNESS_PCT = 55;

    private static final String SHADER_PACK_VERSION = "v4_fix_grey_412npu_flicker_xess3";
    private static final long XESS_OFFICIAL_DLL_SIZE = 77795704L;

    public static final String LAYER_NAME = "VK_LAYER_WINLATOR_fsr4_npu";
    public static final String LAYER_SO   = "libVkLayer_winlator_fsr4_npu.so";
    public static final String LAYER_JSON = "VK_LAYER_WINLATOR_fsr4_npu.json";

    private static final String CTRL_FILE_NAME   = "winlator_fsr4_ctrl";
    private static final String STATUS_FILE_NAME = "winlator_fsr4_status";

    private static final String[] XESS_FSR_BRIDGE_DLLS = {
        "libxess.dll",
        "ffx_fsr3upscaler_x64.dll",
        "ffx_fsr2_api_x64.dll",
        "amd_fidelityfx_vk.dll",
        "amd_fidelityfx_dx12.dll",
        "amd_fidelityfx_upscaler_vk.dll",
        "amd_fidelityfx_upscaler_dx12.dll",
        "amd_fidelityfx_loader_dx12.dll",
    };

    private static final String[] NGX_CORE_BRIDGE_DLLS = {
        "nvngx.dll",
        "_nvngx.dll",
        "nvngx_dlss.dll",
    };

    private static final String[] NVIDIA_SPOOF_DLLS = {
        "nvapi64.dll",
    };

    private static final String[] XESS_OFFICIAL_DLLS = {
        "wl_xess_official.dll",
    };

    private static final String[] ALL_BRIDGE_DLLS = {
        "libxess.dll",
        "wl_xess_official.dll",
        "ffx_fsr3upscaler_x64.dll",
        "ffx_fsr2_api_x64.dll",
        "amd_fidelityfx_vk.dll",
        "amd_fidelityfx_dx12.dll",
        "amd_fidelityfx_upscaler_vk.dll",
        "amd_fidelityfx_upscaler_dx12.dll",
        "amd_fidelityfx_loader_dx12.dll",
        "nvngx.dll",
        "_nvngx.dll",
        "nvngx_dlss.dll",
        "nvapi64.dll",
    };

    /**
     * Real-time telemetry snapshot read by Winlator's in-game left sidebar.
     */
    public static final class LiveStatus {
        public final String configuredMode;
        public final boolean configured;
        public final boolean npuPackPresent;
        public final boolean enabled;
        public final boolean active;
        public final boolean npuActive;
        public final String api;
        public final String quality;
        public final String renderRes;
        public final String outputRes;
        public final String preset;
        public final int gpuUs;
        public final int htpUs;
        public final long dispatches;
        public final String reason;
        public final boolean layerLoaded;
        public final String driverName;
        public final String ahbMode;
        public final String npuState;
        public final String rdr2Patch;
        public final String engine;
        public final String backendTag;
        public final String npuSync;
        public final int sharpnessPct;

        public LiveStatus(String configuredMode, boolean npuPackPresent, boolean enabled,
                          boolean active, boolean npuActive, String api, String quality,
                          String renderRes, String outputRes, String preset,
                          int gpuUs, int htpUs, long dispatches, String reason,
                          boolean layerLoaded, String driverName, String ahbMode,
                          String npuState, String rdr2Patch, String engine,
                          String backendTag, String npuSync, int sharpnessPct) {
            this.configuredMode = configuredMode;
            this.configured = !MODE_OFF.equals(configuredMode);
            this.npuPackPresent = npuPackPresent;
            this.enabled = enabled;
            this.active = active;
            this.npuActive = npuActive;
            this.api = api;
            this.quality = quality;
            this.renderRes = renderRes;
            this.outputRes = outputRes;
            this.preset = preset;
            this.gpuUs = gpuUs;
            this.htpUs = htpUs;
            this.dispatches = dispatches;
            this.reason = reason;
            this.layerLoaded = layerLoaded;
            this.driverName = driverName != null ? driverName : "";
            this.ahbMode = ahbMode != null ? ahbMode : "";
            this.npuState = npuState != null ? npuState : "";
            this.rdr2Patch = rdr2Patch != null ? rdr2Patch : "none";
            this.engine = normalizeEngine(engine);
            this.backendTag = (backendTag != null && !backendTag.isEmpty()) ? backendTag : backendDefaultTag(this.engine);
            this.npuSync = normalizeNpuSync(npuSync);
            this.sharpnessPct = normalizeSharpnessPct(sharpnessPct);
        }
    }

    private static final String[] QNN_NPU_FILES;
    static {
        java.util.ArrayList<String> files = new java.util.ArrayList<>();
        // Built-in self-contained AMD FSR 4.0.2 INT8 + GPU FSR 3.1 + QAIRT v2.48.40 HTP v81/v79 bundle
        files.add("fsr4_v07_i8.wpack");
        files.add("fsr4_builtin_pre.spv");
        files.add("fsr4_builtin_post_a.spv");
        files.add("fsr4_builtin_post_b.spv");
        files.add("fsr3_prepare.spv");
        files.add("fsr3_accumulate.spv");
        files.add("fsr3_rcas.spv");
        files.add("adsp/libQnnHtpV81Skel.so");
        files.add("adsp/libQnnHtpV79Skel.so");
        // Genuine AMD FidelityFX SDK v2.4.0 FSR 4.1.2 Lite INT8 (Adreno Vulkan DP4a GPU + Hexagon HTP NPU)
        for (int i = 0; i <= 10; i++) {
            files.add(String.format(java.util.Locale.ENGLISH, "fsr412_lite/%04d.spv", i));
        }
        files.add("fsr412_lite/0013.spv");
        files.add("fsr412_lite/lite_npu_pack.spv");
        files.add("fsr412_lite/lite_npu_unpack.spv");
        files.add("fsr412_lite/weights.bin");
        files.add("fsr412_lite/fsr412_lite_i8.wpack");
        // Genuine AMD FSR 4.1.1 Full INT8 portable GPU DP4a (quality & performance, 28 passes each)
        for (String preset : new String[] { "quality", "performance" }) {
            for (int i = 0; i <= 27; i++) {
                files.add(String.format(java.util.Locale.ENGLISH, "fsr411_full/%s/pass-%02d.spv", preset, i));
            }
            files.add("fsr411_full/" + preset + "/initializers.bin");
        }
        // Optional external BananaNative FSR 4.1.1 HTP v81 pack override
        files.add("1080/performance/pass-00.spv");
        files.add("1080/performance/pass-01-npu.spv");
        files.add("1080/performance/pass-28.spv");
        files.add("1080/performance/initializers.bin");
        files.add("1080/ultraperf/pass-00.spv");
        files.add("1080/ultraperf/pass-01-npu.spv");
        files.add("1080/ultraperf/pass-28.spv");
        files.add("1080/ultraperf/initializers.bin");
        files.add("v81/nf4_k1h.bin");
        files.add("v81/nf4up_k1h.bin");
        files.add("adsp/libQnnHtpV81.so");
        files.add("adsp/libQairtHtpV81Skel.so");
        files.add("adsp/libqnnhtpv81.cat");
        files.add("adsp/libqairthtpv81.cat");
        files.add("jni/arm64-v8a/libQnnHtp.so");
        files.add("jni/arm64-v8a/libQnnHtpV81Stub.so");
        files.add("jni/arm64-v8a/libQairtHtpV81Stub.so");
        files.add("jni/arm64-v8a/libQnnSystem.so");
        QNN_NPU_FILES = files.toArray(new String[0]);
    }

    private Fsr4NpuManager() {}

    public static String normalizeMode(String raw) {
        if (raw == null) return MODE_OFF;
        String s = raw.trim().toLowerCase();
        switch (s) {
            case MODE_XESS_FSR:
            case MODE_AUTO:
            case MODE_NATIVE:
            case MODE_DLSS:
            case MODE_ULTRAPERF:
                return s;
            default:
                return MODE_OFF;
        }
    }

    public static boolean usesNvidiaSpoof(String mode) {
        String m = normalizeMode(mode);
        return MODE_DLSS.equals(m) || MODE_AUTO.equals(m) || MODE_ULTRAPERF.equals(m);
    }

    public static String normalizePower(String raw) {
        if (raw == null) return POWER_TURBO;
        String s = raw.trim().toLowerCase();
        switch (s) {
            case POWER_BURST:
            case POWER_BALANCED:
            case POWER_LOW:
                return s;
            default:
                return POWER_TURBO;
        }
    }

    public static String normalizeEngine(String raw) {
        if (raw == null) return BACKEND_FSR4_1_LITE_GPU;
        String s = raw.trim().toLowerCase();
        switch (s) {
            case BACKEND_FSR3_GPU:
            case "fsr3":
            case "gpu":
                return BACKEND_FSR3_GPU;
            case BACKEND_XESS3_GPU:
            case "xess3":
            case "xess":
                return BACKEND_XESS3_GPU;
            case BACKEND_FSR4_0_NPU:
            case "fsr4":
            case "fsr4_npu":
            case "npu":
                return BACKEND_FSR4_0_NPU;
            case BACKEND_FSR4_1_LITE_NPU:
            case "fsr412_lite_npu":
                return BACKEND_FSR4_1_LITE_NPU;
            case BACKEND_FSR4_1_FULL_NPU:
            case "fsr411_full_npu":
                return BACKEND_FSR4_1_FULL_NPU;
            case BACKEND_FSR4_1_LITE_GPU:
            case "fsr412_lite_gpu":
                return BACKEND_FSR4_1_LITE_GPU;
            case BACKEND_FSR4_1_FULL_GPU:
            case "fsr411_full_gpu":
                return BACKEND_FSR4_1_FULL_GPU;
            default:
                return BACKEND_FSR4_1_LITE_GPU;
        }
    }

    public static boolean isNpuBackend(String backend) {
        String b = normalizeEngine(backend);
        return BACKEND_FSR4_0_NPU.equals(b)
                || BACKEND_FSR4_1_LITE_NPU.equals(b)
                || BACKEND_FSR4_1_FULL_NPU.equals(b);
    }

    public static boolean isFsr4Backend(String backend) {
        String b = normalizeEngine(backend);
        return !BACKEND_FSR3_GPU.equals(b) && !BACKEND_XESS3_GPU.equals(b);
    }

    public static String backendDefaultTag(String backend) {
        switch (normalizeEngine(backend)) {
            case BACKEND_FSR3_GPU:        return "FSR3.1-GPU";
            case BACKEND_XESS3_GPU:       return "XeSS3-DP4a";
            case BACKEND_FSR4_0_NPU:      return "FSR4.0-NPU";
            case BACKEND_FSR4_1_LITE_NPU: return "FSR4.1-Lite-NPU";
            case BACKEND_FSR4_1_FULL_NPU: return "FSR4.1-Full-NPU";
            case BACKEND_FSR4_1_LITE_GPU: return "FSR4.1-Lite-GPU";
            case BACKEND_FSR4_1_FULL_GPU: return "FSR4.1-Full-GPU";
            default:                      return "FSR4.1-Lite-GPU";
        }
    }

    public static String backendDisplayName(String backend) {
        switch (normalizeEngine(backend)) {
            case BACKEND_FSR3_GPU:        return "FSR 3.1 (GPU)";
            case BACKEND_XESS3_GPU:       return "XeSS 3.0 DP4a (GPU)";
            case BACKEND_FSR4_0_NPU:      return "FSR 4.0.2 INT8 (NPU)";
            case BACKEND_FSR4_1_LITE_NPU: return "FSR 4.1.2 Lite INT8 (NPU)";
            case BACKEND_FSR4_1_FULL_NPU: return "FSR 4.1.2 Full INT8 (NPU)";
            case BACKEND_FSR4_1_LITE_GPU: return "FSR 4.1.2 Lite INT8 (GPU)";
            case BACKEND_FSR4_1_FULL_GPU: return "FSR 4.1.2 Full INT8 (GPU)";
            default:                      return "FSR 4.1.2 Lite INT8 (GPU)";
        }
    }

    public static String normalizeNpuSync(String raw) {
        if (raw == null) return SYNC_ASYNC;
        String s = raw.trim().toLowerCase();
        return ("sync".equals(s) || "1".equals(s) || "true".equals(s)) ? SYNC_SYNC : SYNC_ASYNC;
    }

    public static int normalizeSharpnessPct(int pct) {
        return Math.max(0, Math.min(100, pct));
    }

    public static String resolveMode(Container container, Shortcut shortcut) {
        if (shortcut != null) {
            String v = shortcut.getExtra("fsr4NpuMode", null);
            if (v != null && !v.isEmpty()) return normalizeMode(v);
        }
        return container != null ? normalizeMode(container.getFsr4NpuMode()) : MODE_OFF;
    }

    public static String resolvePower(Container container, Shortcut shortcut) {
        if (shortcut != null) {
            String v = shortcut.getExtra("fsr4NpuPower", null);
            if (v != null && !v.isEmpty()) return normalizePower(v);
        }
        return container != null ? normalizePower(container.getFsr4NpuPower()) : POWER_TURBO;
    }

    public static String resolveEngine(Container container, Shortcut shortcut) {
        if (shortcut != null) {
            String v = shortcut.getExtra("fsr4NpuEngine", null);
            if (v != null && !v.isEmpty()) return normalizeEngine(v);
        }
        return container != null ? normalizeEngine(container.getFsr4NpuEngine()) : BACKEND_FSR4_1_LITE_GPU;
    }

    public static String resolveNpuSync(Container container, Shortcut shortcut) {
        if (shortcut != null) {
            String v = shortcut.getExtra("fsr4NpuSync", null);
            if (v != null && !v.isEmpty()) return normalizeNpuSync(v);
        }
        return container != null ? normalizeNpuSync(container.getFsr4NpuSync()) : SYNC_ASYNC;
    }

    public static int resolveSharpnessPct(Container container, Shortcut shortcut) {
        if (shortcut != null) {
            String v = shortcut.getExtra("fsr4Sharpness", null);
            if (v != null && !v.isEmpty()) {
                try { return normalizeSharpnessPct(Integer.parseInt(v.trim())); } catch (NumberFormatException ignored) {}
            }
        }
        return container != null ? normalizeSharpnessPct(container.getFsr4Sharpness()) : DEFAULT_SHARPNESS_PCT;
    }

    public static File getCtrlFile(ImageFs imageFs) {
        return new File(imageFs.getTmpDir(), CTRL_FILE_NAME);
    }

    public static File getStatusFile(ImageFs imageFs) {
        return new File(imageFs.getTmpDir(), STATUS_FILE_NAME);
    }

    public static boolean hasNpuPackInstalled(Context context) {
        File dir = new File(context.getFilesDir(), "fsr4");
        boolean hasBuiltin = new File(dir, "fsr4_v07_i8.wpack").isFile()
                && new File(dir, "fsr4_builtin_pre.spv").isFile()
                && new File(dir, "fsr4_builtin_post_a.spv").isFile()
                && new File(dir, "fsr4_builtin_post_b.spv").isFile()
                && (new File(dir, "adsp/libQnnHtpV81Skel.so").isFile()
                    || new File(dir, "adsp/libQnnHtpV79Skel.so").isFile());
        if (hasBuiltin) return true;
        return new File(dir, "v81/nf4_k1h.bin").isFile()
                && new File(dir, "1080/performance/pass-00.spv").isFile()
                && new File(dir, "1080/performance/pass-01-npu.spv").isFile()
                && new File(dir, "1080/performance/pass-28.spv").isFile();
    }

    public static boolean isLiveEnabled(ImageFs imageFs) {
        File f = getCtrlFile(imageFs);
        if (!f.isFile()) return true;
        String txt = FileUtils.readString(f);
        if (txt == null) return true;
        boolean enabled = true;
        int lineNo = 0;
        for (String line : txt.split("\n")) {
            String s = line.trim().toLowerCase();
            if (s.isEmpty()) continue;
            if (s.startsWith("enabled=")) {
                String v = s.substring(8).trim();
                enabled = !(v.equals("0") || v.equals("off") || v.equals("false"));
            } else if (lineNo == 0 && !s.contains("=")) {
                enabled = !(s.equals("0") || s.equals("off") || s.equals("false"));
            }
            lineNo++;
        }
        return enabled;
    }

    public static String readLiveEngine(ImageFs imageFs, String fallbackEngine) {
        String eng = normalizeEngine(fallbackEngine);
        File f = getCtrlFile(imageFs);
        if (!f.isFile()) return eng;
        String txt = FileUtils.readString(f);
        if (txt == null) return eng;
        for (String line : txt.split("\n")) {
            String s = line.trim().toLowerCase();
            if (s.startsWith("backend=")) {
                eng = normalizeEngine(s.substring(8).trim());
            } else if (s.startsWith("engine=")) {
                eng = normalizeEngine(s.substring(7).trim());
            }
        }
        return eng;
    }

    public static String readLiveNpuSync(ImageFs imageFs, String fallbackSync) {
        String sync = normalizeNpuSync(fallbackSync);
        File f = getCtrlFile(imageFs);
        if (!f.isFile()) return sync;
        String txt = FileUtils.readString(f);
        if (txt == null) return sync;
        for (String line : txt.split("\n")) {
            String s = line.trim().toLowerCase();
            if (s.startsWith("npu_sync=")) {
                sync = normalizeNpuSync(s.substring(9).trim());
            }
        }
        return sync;
    }

    public static int readLiveSharpnessPct(ImageFs imageFs, int fallbackPct) {
        int pct = normalizeSharpnessPct(fallbackPct);
        File f = getCtrlFile(imageFs);
        if (!f.isFile()) return pct;
        String txt = FileUtils.readString(f);
        if (txt == null) return pct;
        for (String line : txt.split("\n")) {
            String s = line.trim().toLowerCase();
            if (s.startsWith("sharpness=")) {
                try {
                    float v = Float.parseFloat(s.substring(10).trim());
                    pct = normalizeSharpnessPct(Math.round(v * 100.0f));
                } catch (NumberFormatException ignored) {}
            }
        }
        return pct;
    }

    public static void writeLiveCtrl(ImageFs imageFs, boolean enabled, String backend, String npuSync, int sharpnessPct) {
        File tmpDir = imageFs.getTmpDir();
        if (!tmpDir.exists()) tmpDir.mkdirs();
        String normB = normalizeEngine(backend);
        String normSync = normalizeNpuSync(npuSync);
        int normPct = normalizeSharpnessPct(sharpnessPct);
        String content = String.format(java.util.Locale.ENGLISH,
                "enabled=%d\nbackend=%s\nengine=%s\nnpu_sync=%s\nsharpness=%.2f\n",
                enabled ? 1 : 0, normB, normB, normSync, normPct / 100.0f);
        FileUtils.writeString(getCtrlFile(imageFs), content);
    }

    public static void writeLiveCtrl(ImageFs imageFs, boolean enabled, String engine) {
        writeLiveCtrl(imageFs, enabled, engine,
                readLiveNpuSync(imageFs, SYNC_ASYNC),
                readLiveSharpnessPct(imageFs, DEFAULT_SHARPNESS_PCT));
    }

    public static void setLiveEnabled(ImageFs imageFs, boolean enabled) {
        writeLiveCtrl(imageFs, enabled,
                readLiveEngine(imageFs, BACKEND_FSR4_1_LITE_GPU),
                readLiveNpuSync(imageFs, SYNC_ASYNC),
                readLiveSharpnessPct(imageFs, DEFAULT_SHARPNESS_PCT));
    }

    public static void setLiveEngine(ImageFs imageFs, String engine) {
        writeLiveCtrl(imageFs, isLiveEnabled(imageFs), engine,
                readLiveNpuSync(imageFs, SYNC_ASYNC),
                readLiveSharpnessPct(imageFs, DEFAULT_SHARPNESS_PCT));
    }

    public static void setLiveNpuSync(ImageFs imageFs, String npuSync) {
        writeLiveCtrl(imageFs, isLiveEnabled(imageFs),
                readLiveEngine(imageFs, BACKEND_FSR4_1_LITE_GPU),
                npuSync,
                readLiveSharpnessPct(imageFs, DEFAULT_SHARPNESS_PCT));
    }

    public static void setLiveSharpnessPct(ImageFs imageFs, int sharpnessPct) {
        writeLiveCtrl(imageFs, isLiveEnabled(imageFs),
                readLiveEngine(imageFs, BACKEND_FSR4_1_LITE_GPU),
                readLiveNpuSync(imageFs, SYNC_ASYNC),
                sharpnessPct);
    }

    public static LiveStatus readLiveStatus(Context context, ImageFs imageFs,
                                            Container container, Shortcut shortcut) {
        String mode = resolveMode(container, shortcut);
        String defaultEngine = resolveEngine(container, shortcut);
        String defaultSync = resolveNpuSync(container, shortcut);
        int defaultSharp = resolveSharpnessPct(container, shortcut);
        String ctrlEngine = readLiveEngine(imageFs, defaultEngine);
        String ctrlSync = readLiveNpuSync(imageFs, defaultSync);
        int ctrlSharp = readLiveSharpnessPct(imageFs, defaultSharp);
        boolean packReady = hasNpuPackInstalled(context);
        if (MODE_OFF.equals(mode)) {
            return new LiveStatus(mode, packReady, false, false, false,
                    "None", "Off", "", "", "perf", 0, 0, 0L, "disabled_in_container",
                    false, "", "", "", "none", ctrlEngine, "Off", ctrlSync, ctrlSharp);
        }

        boolean ctrlEnabled = isLiveEnabled(imageFs);
        File sf = getStatusFile(imageFs);
        String raw = sf.isFile() ? FileUtils.readString(sf) : null;
        if (raw == null || raw.trim().isEmpty()) {
            return new LiveStatus(mode, packReady, ctrlEnabled, false, false,
                    "None", "Standby", "", "", "perf", 0, 0, 0L,
                    packReady ? "waiting_for_game" : "missing_npu_pack",
                    false, "", "", "", "none", ctrlEngine, backendDefaultTag(ctrlEngine), ctrlSync, ctrlSharp);
        }

        boolean enabled = ctrlEnabled;
        boolean active = false;
        boolean npu = false;
        String api = "None";
        String quality = "Standby";
        String render = "";
        String output = "";
        String preset = "perf";
        int gpuUs = 0;
        int htpUs = 0;
        long dispatches = 0L;
        String reason = "waiting_for_game";
        long tsMs = 0L;
        boolean layerLoaded = false;
        String driverName = "";
        String ahbMode = "";
        String npuState = "";
        String rdr2Patch = "none";
        String engine = ctrlEngine;
        String backendTag = backendDefaultTag(ctrlEngine);
        String npuSync = ctrlSync;
        int sharpnessPct = ctrlSharp;

        for (String line : raw.split("\n")) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String k = line.substring(0, eq).trim();
            String v = line.substring(eq + 1).trim();
            switch (k) {
                case "layer":       layerLoaded = "1".equals(v); break;
                case "driver":      driverName = v; break;
                case "ahb":         ahbMode = v; break;
                case "npu_state":   npuState = v; break;
                case "rdr2_patch":  rdr2Patch = v; break;
                case "backend":     engine = normalizeEngine(v); break;
                case "backend_tag": backendTag = v; break;
                case "npu_sync":    npuSync = normalizeNpuSync(v); break;
                case "sharpness":
                    try { sharpnessPct = normalizeSharpnessPct(Math.round(Float.parseFloat(v) * 100.0f)); } catch (NumberFormatException ignored) {}
                    break;
                case "enabled":     enabled = "1".equals(v); break;
                case "active":      active = "1".equals(v); break;
                case "npu":         npu = "1".equals(v); break;
                case "api":         api = v; break;
                case "quality":     quality = v; break;
                case "render":      render = v; break;
                case "output":      output = v; break;
                case "preset":      preset = v; break;
                case "reason":      reason = v; break;
                case "gpu_us":
                    try { gpuUs = Integer.parseInt(v); } catch (NumberFormatException ignored) {}
                    break;
                case "htp_us":
                    try { htpUs = Integer.parseInt(v); } catch (NumberFormatException ignored) {}
                    break;
                case "dispatches":
                    try { dispatches = Long.parseLong(v); } catch (NumberFormatException ignored) {}
                    break;
                case "ts_ms":
                    try { tsMs = Long.parseLong(v); } catch (NumberFormatException ignored) {}
                    break;
            }
        }

        long now = System.currentTimeMillis();
        if (tsMs > 0L && (now - tsMs) > 3000L) {
            active = false;
            npu = false;
            if (!"disabled_by_user".equals(reason)) {
                quality = "Standby";
                reason = "idle";
            }
        }

        // Reflect user toggle & backend switches immediately in UI even before next frame writes back
        enabled = ctrlEnabled;
        if (!ctrlEngine.equals(engine)) {
            engine = ctrlEngine;
            backendTag = backendDefaultTag(ctrlEngine);
        }
        npuSync = ctrlSync;
        sharpnessPct = ctrlSharp;
        if (!ctrlEnabled) {
            active = false;
            npu = false;
            backendTag = "Off";
            reason = "disabled_by_user";
        } else if (!isNpuBackend(engine)) {
            npu = false;
        }

        return new LiveStatus(mode, packReady, enabled, active, npu,
                api, quality, render, output, preset, gpuUs, htpUs, dispatches, reason,
                layerLoaded, driverName, ahbMode, npuState, rdr2Patch, engine,
                backendTag, npuSync, sharpnessPct);
    }

    private static final String NV_SIG_OVERRIDE_GUID = "{41FCC608-8496-4DEF-B43E-7D9BD675A6FF}";
    private static final String BRIDGE_MARKER = ".wl_fsr4_bridge_staged";

    /**
     * Prepares native layer, Windows bridge DLLs, NPU assets, and environment variables
     * when FSR 4 NPU mode is enabled for the container/shortcut.
     * When set to Off (Normal Device Mode), cleanly restores original DLLs and removes
     * all NVIDIA/NGX registry keys so games see the unmodified device.
     */
    public static void prepareAndApply(Context context, ImageFs imageFs, Container container,
                                       Shortcut shortcut, EnvVars envVars) {
        String mode = resolveMode(container, shortcut);
        File statusFile = getStatusFile(imageFs);
        if (statusFile.exists()) statusFile.delete();

        File winePrefixDir = resolveWinePrefixDir(imageFs, container);
        File imageFsPrefix = new File(imageFs.getRootDir(), ImageFs.WINEPREFIX);

        if (MODE_OFF.equals(mode)) {
            removeLayerFromEnv(envVars, LAYER_NAME);
            removeVulkanLayerManifests(imageFs);
            envVars.put("WINLATOR_FSR4_DISABLE_LAYER", "1");
            setLiveEnabled(imageFs, false);
            deleteRecursive(getBuiltinDir(imageFs));
            restoreNormalDevicePrefix(winePrefixDir);
            if (!imageFsPrefix.equals(winePrefixDir) && imageFsPrefix.isDirectory()) {
                restoreNormalDevicePrefix(imageFsPrefix);
            }
            return;
        }

        String power = resolvePower(container, shortcut);
        String engine = resolveEngine(container, shortcut);
        String npuSync = resolveNpuSync(container, shortcut);
        int sharpnessPct = resolveSharpnessPct(container, shortcut);
        File fsr4PrivateDir = new File(context.getFilesDir(), "fsr4");
        fsr4PrivateDir.mkdirs();

        // Initialize live sidebar control file to ON with configured backend, sync mode, and RCAS sharpness
        writeLiveCtrl(imageFs, true, engine, npuSync, sharpnessPct);

        boolean wantDlss = usesNvidiaSpoof(mode);
        boolean wantRdna4 = MODE_NATIVE.equals(mode);

        // 1. Install Android Vulkan Layer (.so + explicit manifest JSON) into imagefs
        installVulkanLayer(context, imageFs);

        // 2. Stage Windows x86_64 bridge DLLs into Wine system32 (both container prefix and imageFs prefix)
        installBridgeDlls(context, winePrefixDir, wantDlss);
        if (!imageFsPrefix.equals(winePrefixDir) && imageFsPrefix.isDirectory()) {
            installBridgeDlls(context, imageFsPrefix, wantDlss);
        }

        // 2b. Stage Wine-builtin-stamped XeSS + FSR 2/3/4 DLLs into WINEDLLPATH so =b,n overrides
        //     game-local libxess.dll / ffx_fsr3upscaler_x64.dll / ffx_fsr2_api_x64.dll cleanly!
        File builtinDir = installBuiltinOverrideDlls(context, imageFs);
        if (builtinDir != null && builtinDir.isDirectory()) {
            prependColonEnv(envVars, "WINEDLLPATH", builtinDir.getAbsolutePath());
        }

        // 3. Sync proprietary QNN HTP v81 + FSR 4.1.1 assets (runtime external dir OR APK assets)
        int stagedCount = syncNpuAssets(context, fsr4PrivateDir);
        Log.i(TAG, "FSR 4 NPU mode=" + mode + " nvidiaSpoof=" + wantDlss + " power=" + power
                + " dir=" + fsr4PrivateDir.getAbsolutePath() + " stagedAssets=" + stagedCount);

        // 4. Wire environment variables
        // Register ONLY via implicit_layer.d (and remove any explicit VK_INSTANCE_LAYERS duplicate)
        // so the Khronos Vulkan loader loads our layer cleanly ONCE without double-chaining!
        envVars.remove("WINLATOR_FSR4_DISABLE_LAYER");
        removeLayerFromEnv(envVars, LAYER_NAME);
        File implicitDir = new File(imageFs.getShareDir(), "vulkan/implicit_layer.d");
        appendColonEnv(envVars, "VK_ADD_IMPLICIT_LAYER_PATH", implicitDir.getAbsolutePath());
        envVars.put("WINLATOR_FSR4_DIR", fsr4PrivateDir.getAbsolutePath());
        envVars.put("DM_FSR4_DIR", fsr4PrivateDir.getAbsolutePath());
        envVars.put("WINLATOR_FSR4_POWER", power);
        envVars.put("WINLATOR_FSR4_BACKEND", engine);
        envVars.put("WINLATOR_FSR4_ENGINE", engine);
        envVars.put("WINLATOR_FSR4_NPU_SYNC", npuSync);
        envVars.put("WINLATOR_FSR4_SHARPNESS", String.format(java.util.Locale.ENGLISH, "%.2f", sharpnessPct / 100.0f));
        envVars.put("WINLATOR_FSR4_PRESET", MODE_ULTRAPERF.equals(mode) ? "ultraperf" : "auto");
        envVars.put("WINLATOR_FSR4_CTRL_FILE", getCtrlFile(imageFs).getAbsolutePath());
        envVars.put("WINLATOR_FSR4_STATUS_FILE", statusFile.getAbsolutePath());

        String nativeLibDir = context.getApplicationInfo().nativeLibraryDir;
        File jniDir = new File(fsr4PrivateDir, "jni/arm64-v8a");
        if (jniDir.isDirectory()) {
            appendColonEnv(envVars, "LD_LIBRARY_PATH", jniDir.getAbsolutePath());
        }
        if (nativeLibDir != null && !nativeLibDir.isEmpty()) {
            appendColonEnv(envVars, "LD_LIBRARY_PATH", nativeLibDir);
            envVars.put("WINLATOR_FSR4_NATIVELIB_DIR", nativeLibDir);
        }

        String adspPath = new File(fsr4PrivateDir, "adsp").getAbsolutePath()
                + ";/vendor/dsp/cdsp;/vendor/lib/rfsa/adsp;/system/lib/rfsa/adsp"
                + (nativeLibDir != null && !nativeLibDir.isEmpty() ? ";" + nativeLibDir : "");
        envVars.put("ADSP_LIBRARY_PATH", adspPath);

        // Resolve effective VRAM (MB) from Winlator's Max Device Memory / Video Memory settings
        // so NVIDIA RTX 2060 spoof (6 GB default) never overrides the user's Winlator VRAM setting.
        int maxDevMemMb = parsePositiveInt(readDelimitedConfigValue(
                shortcut != null ? shortcut.getExtra("graphicsDriverConfig", container != null ? container.getGraphicsDriverConfig() : "")
                        : (container != null ? container.getGraphicsDriverConfig() : ""),
                "maxDeviceMemory", ';'));
        if (maxDevMemMb <= 0) {
            maxDevMemMb = parsePositiveInt(envVars.get("WRAPPER_VMEM_MAX_SIZE"));
        }
        int videoMemMb = parsePositiveInt(readDelimitedConfigValue(
                shortcut != null ? shortcut.getExtra("dxwrapperConfig", container != null ? container.getDXWrapperConfig() : "")
                        : (container != null ? container.getDXWrapperConfig() : ""),
                "videoMemorySize", ','));
        int autoVramMb = queryDeviceAutoVramMb(context);
        boolean explicitVram = false;
        int effectiveVramMb;
        if (maxDevMemMb > 0) {
            effectiveVramMb = maxDevMemMb;
            explicitVram = true;
        } else if (videoMemMb > 0 && videoMemMb != 2048) {
            effectiveVramMb = videoMemMb;
            explicitVram = true;
        } else {
            effectiveVramMb = autoVramMb;
        }
        envVars.put("WINLATOR_FSR4_VRAM_MB", String.valueOf(effectiveVramMb));
        envVars.put("WINLATOR_FSR4_VRAM_OVERRIDE", explicitVram ? "1" : "0");
        if (explicitVram) {
            envVars.put("WRAPPER_VMEM_MAX_SIZE", String.valueOf(effectiveVramMb));
        }

        if (wantRdna4) {
            // Unlock Shader Model 6.8 ONLY for Native FSR 4 (RDNA 4) DX12 games;
            // forcing SM 6.8 on Turnip v38 breaks RDR2/FSR2 shaders.
            envVars.put("VKD3D_SHADER_MODEL", "6_8");
            envVars.put("WINLATOR_FSR4_SPOOF_DLSS", "0");
            envVars.put("WINLATOR_FSR4_GPU_SPOOF", "rdna4");
            envVars.put("WRAPPER_DEVICE_NAME", "AMD Radeon RX 9070 XT");
            envVars.put("WRAPPER_VENDOR_ID", "4098");
            envVars.put("WRAPPER_DEVICE_ID", "30032");
            appendDxvkConfig(envVars, "dxgi.customVendorId = 1002; dxgi.customDeviceId = 7550; dxgi.customDeviceDesc = \"AMD Radeon RX 9070 XT\""
                    + (explicitVram ? "; dxgi.maxDeviceMemory = " + effectiveVramMb : ""));
            removeNgxRegistryKeys(winePrefixDir);
            if (!imageFsPrefix.equals(winePrefixDir) && imageFsPrefix.isDirectory()) {
                removeNgxRegistryKeys(imageFsPrefix);
            }
        } else if (wantDlss) {
            envVars.put("WINLATOR_FSR4_SPOOF_DLSS", "1");
            envVars.put("WINLATOR_FSR4_GPU_SPOOF", "rtx");
            envVars.put("PROTON_ENABLE_NVAPI", "1");
            envVars.put("PROTON_FORCE_NVAPI", "1");
            envVars.put("DXVK_ENABLE_NVAPI", "1");
            envVars.put("WINE_HIDE_NVIDIA_GPU", "0");
            envVars.put("WRAPPER_DEVICE_NAME", "NVIDIA GeForce RTX 2060");
            envVars.put("WRAPPER_VENDOR_ID", "4318");
            envVars.put("WRAPPER_DEVICE_ID", "7944");
            appendDxvkConfig(envVars, "dxgi.hideNvidiaGpu = False; dxgi.customVendorId = 10de; dxgi.customDeviceId = 1f08; dxgi.customDeviceDesc = \"NVIDIA GeForce RTX 2060\""
                    + (explicitVram ? "; dxgi.maxDeviceMemory = " + effectiveVramMb : ""));
            applyNgxRegistryKeys(winePrefixDir);
            if (!imageFsPrefix.equals(winePrefixDir) && imageFsPrefix.isDirectory()) {
                applyNgxRegistryKeys(imageFsPrefix);
            }
        } else {
            // MODE_XESS_FSR: ZERO GPU spoofing — authentic Adreno/Turnip reported to the game!
            // Keep NGXCore path & signature override staged (passive, zero GPU spoof) so our
            // built-in RDR2 OptiPatcher can route RDR2 DLSS -> Hexagon NPU without spoofing.
            envVars.put("WINLATOR_FSR4_SPOOF_DLSS", "0");
            envVars.put("WINLATOR_FSR4_GPU_SPOOF", "off");
            if (explicitVram) {
                appendDxvkConfig(envVars, "dxgi.maxDeviceMemory = " + effectiveVramMb);
            }
            applyNgxRegistryKeys(winePrefixDir);
            if (!imageFsPrefix.equals(winePrefixDir) && imageFsPrefix.isDirectory()) {
                applyNgxRegistryKeys(imageFsPrefix);
            }
        }

        // Override Wine DLL resolution:
        //  - XeSS / FSR 2 / FSR 3 / FidelityFX 2.0 use =b,n so our WINEDLLPATH builtin bridges
        //    override game-local copies without modifying game directories.
        //  - _nvngx/nvngx are passive bridges for OptiPatcher-unlocked games (e.g. RDR2).
        //  - nvapi64 is ONLY enabled when NVIDIA spoofing is explicitly turned ON.
        String overrides = "libxess=b,n;wl_xess_official=n;ffx_fsr3upscaler_x64=b,n;ffx_fsr2_api_x64=b,n;"
                + "amd_fidelityfx_vk=b,n;amd_fidelityfx_dx12=b,n;"
                + "amd_fidelityfx_upscaler_vk=b,n;amd_fidelityfx_upscaler_dx12=b,n;"
                + "amd_fidelityfx_loader_dx12=b,n;nvngx=n,b;_nvngx=n,b";
        if (wantDlss) {
            overrides += ";nvapi64=n,b";
        }
        appendSemicolonEnv(envVars, "WINEDLLOVERRIDES", overrides);
    }

    private static String readDelimitedConfigValue(String cfg, String key, char sep) {
        if (cfg == null || cfg.isEmpty() || key == null) return "";
        String prefix = key + "=";
        int start = 0;
        int len = cfg.length();
        while (start <= len) {
            int end = cfg.indexOf(sep, start);
            if (end < 0) end = len;
            String part = cfg.substring(start, end).trim();
            if (part.startsWith(prefix)) {
                return part.substring(prefix.length()).trim();
            }
            start = end + 1;
        }
        return "";
    }

    private static int parsePositiveInt(String s) {
        if (s == null || s.isEmpty()) return 0;
        try {
            int v = Integer.parseInt(s.trim());
            return v > 0 ? v : 0;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static int queryDeviceAutoVramMb(Context context) {
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                long totalMb = mi.totalMem / (1024L * 1024L);
                if (totalMb >= 4096L) {
                    // Report ~75% of unified device RAM (e.g. ~12 GB on 16 GB phone, ~9 GB on 12 GB phone)
                    long vramMb = (totalMb * 3L) / 4L;
                    return (int) Math.max(4096L, Math.min(vramMb, 32768L));
                }
            }
        } catch (Throwable ignored) {}
        return 12288;
    }

    private static File resolveWinePrefixDir(ImageFs imageFs, Container container) {
        if (container != null && container.getRootDir() != null) {
            File containerWine = new File(container.getRootDir(), ".wine");
            if (containerWine.isDirectory()) return containerWine;
        }
        return new File(imageFs.getRootDir(), ImageFs.WINEPREFIX);
    }

    /**
     * Populates NGXCore paths AND NVIDIA signature-check override keys ({41FCC608-...}=hex:01)
     * required by nvsdk_ngx.lib (RDR2, Cyberpunk 2077 Streamline, etc.) to load our unsigned
     * _nvngx.dll / nvngx.dll bridge from C:\windows\system32.
     */
    private static void applyNgxRegistryKeys(File winePrefixDir) {
        File ngxModelsDir = new File(winePrefixDir, "drive_c/ProgramData/NVIDIA/NGX/models");
        ngxModelsDir.mkdirs();

        File systemRegFile = new File(winePrefixDir, "system.reg");
        if (!systemRegFile.isFile()) return;
        byte[] sigOverrideOn = new byte[] { 0x01 };
        try (WineRegistryEditor reg = new WineRegistryEditor(systemRegFile)) {
            // Create parent keys top-down (WineRegistryEditor matches parent prefix case-sensitively)
            reg.setHexValue("Software\\NVIDIA Corporation\\Global", NV_SIG_OVERRIDE_GUID, sigOverrideOn);
            reg.setStringValue("Software\\NVIDIA Corporation\\Global\\NGXCore", "FullPath", "C:\\windows\\system32");
            reg.setStringValue("Software\\NVIDIA Corporation\\Global\\NGXCore", "NGXPath", "C:\\windows\\system32");
            reg.setDwordValue("Software\\NVIDIA Corporation\\Global\\NGXCore", "Enable", 1);

            reg.setHexValue("System\\ControlSet001\\Services\\nvlddmkm", NV_SIG_OVERRIDE_GUID, sigOverrideOn);
            reg.setStringValue("System\\ControlSet001\\Services\\nvlddmkm\\NGXCore", "NGXPath", "C:\\windows\\system32");
            reg.setStringValue("System\\ControlSet001\\Services\\nvlddmkm\\NGXCore", "FullPath", "C:\\windows\\system32");
            reg.setDwordValue("System\\ControlSet001\\Services\\nvlddmkm\\NGXCore", "Enable", 1);

            reg.setHexValue("System\\CurrentControlSet\\Services\\nvlddmkm", NV_SIG_OVERRIDE_GUID, sigOverrideOn);
            reg.setStringValue("System\\CurrentControlSet\\Services\\nvlddmkm\\NGXCore", "NGXPath", "C:\\windows\\system32");
            reg.setStringValue("System\\CurrentControlSet\\Services\\nvlddmkm\\NGXCore", "FullPath", "C:\\windows\\system32");
            reg.setDwordValue("System\\CurrentControlSet\\Services\\nvlddmkm\\NGXCore", "Enable", 1);
        } catch (Exception e) {
            Log.w(TAG, "Failed to write NGXCore registry keys: " + e.getMessage());
        }
    }

    private static void removeNgxRegistryKeys(File winePrefixDir) {
        File systemRegFile = new File(winePrefixDir, "system.reg");
        if (!systemRegFile.isFile()) return;
        try (WineRegistryEditor reg = new WineRegistryEditor(systemRegFile)) {
            reg.removeKey("Software\\NVIDIA Corporation\\Global\\NGXCore");
            reg.removeValue("Software\\NVIDIA Corporation\\Global", NV_SIG_OVERRIDE_GUID);
            reg.removeKey("System\\ControlSet001\\Services\\nvlddmkm\\NGXCore");
            reg.removeValue("System\\ControlSet001\\Services\\nvlddmkm", NV_SIG_OVERRIDE_GUID);
            reg.removeKey("System\\CurrentControlSet\\Services\\nvlddmkm\\NGXCore");
            reg.removeValue("System\\CurrentControlSet\\Services\\nvlddmkm", NV_SIG_OVERRIDE_GUID);
        } catch (Exception e) {
            Log.w(TAG, "Failed to clean NGXCore registry keys: " + e.getMessage());
        }
    }

    private static File getBuiltinDir(ImageFs imageFs) {
        return new File(imageFs.getLibDir(), "fsr4_builtin");
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) deleteRecursive(k);
            }
        }
        f.delete();
    }

    private static void restoreDllList(File sys32, String[] dlls) {
        for (String dll : dlls) {
            File dst = new File(sys32, dll);
            File backup = new File(sys32, dll + ".wl_fsr4_orig");
            File added = new File(sys32, dll + ".wl_fsr4_added");
            try {
                if (backup.isFile()) {
                    java.nio.file.Files.move(backup.toPath(), dst.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } else if (added.isFile()) {
                    java.nio.file.Files.deleteIfExists(dst.toPath());
                }
                java.nio.file.Files.deleteIfExists(added.toPath());
            } catch (IOException error) {
                throw new IllegalStateException("Could not restore " + dll, error);
            }
        }
    }

    static void restoreNormalDevicePrefix(File winePrefixDir) {
        if (winePrefixDir == null || !winePrefixDir.isDirectory()) return;
        File sys32 = new File(winePrefixDir, "drive_c/windows/system32");
        File marker = new File(sys32, BRIDGE_MARKER);
        if (!marker.isFile()) return;
        removeNgxRegistryKeys(winePrefixDir);
        restoreDllList(sys32, ALL_BRIDGE_DLLS);
        marker.delete();
        Log.i(TAG, "Restored Normal Device Mode in " + sys32.getAbsolutePath());
    }

    private static void removeVulkanLayerManifests(ImageFs imageFs) {
        new File(imageFs.getShareDir(), "vulkan/implicit_layer.d/" + LAYER_JSON).delete();
        new File(imageFs.getShareDir(), "vulkan/explicit_layer.d/" + LAYER_JSON).delete();
    }

    private static void installVulkanLayer(Context context, ImageFs imageFs) {
        String nativeLibDir = context.getApplicationInfo().nativeLibraryDir;
        File srcSo = new File(nativeLibDir, LAYER_SO);
        File dstLibDir = imageFs.getLibDir();
        dstLibDir.mkdirs();
        File dstSo = new File(dstLibDir, LAYER_SO);
        try {
            if (srcSo.isFile()) {
                FileUtils.copy(srcSo, dstSo);
                FileUtils.chmod(dstSo, 0755);
            } else {
                Log.w(TAG, "Vulkan layer not found in APK nativeLibraryDir: " + srcSo.getAbsolutePath());
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to stage " + LAYER_SO + ": " + e.getMessage());
        }

        // Install ONLY into implicit_layer.d (and remove any stale explicit_layer.d copy) so
        // the Khronos Vulkan loader loads our layer cleanly ONCE and never double-chains it.
        new File(imageFs.getShareDir(), "vulkan/explicit_layer.d/" + LAYER_JSON).delete();
        File implicitDir = new File(imageFs.getShareDir(), "vulkan/implicit_layer.d");
        implicitDir.mkdirs();
        String implicitJson = "{\n"
                + "  \"file_format_version\": \"1.0.0\",\n"
                + "  \"layer\": {\n"
                + "    \"name\": \"" + LAYER_NAME + "\",\n"
                + "    \"type\": \"GLOBAL\",\n"
                + "    \"library_path\": \"" + dstSo.getAbsolutePath() + "\",\n"
                + "    \"api_version\": \"1.3.275\",\n"
                + "    \"implementation_version\": \"1\",\n"
                + "    \"description\": \"Winlator Ludashi FSR 4.1.1 Hexagon HTP NPU Upscaler Layer\",\n"
                + "    \"disable_environment\": {\n"
                + "      \"WINLATOR_FSR4_DISABLE_LAYER\": \"1\"\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        FileUtils.writeString(new File(implicitDir, LAYER_JSON), implicitJson);
    }

    private static void stageBridgeDll(AssetManager assets, File sys32, String dll, byte[] buffer) {
        File dst = new File(sys32, dll);
        File backup = new File(sys32, dll + ".wl_fsr4_orig");
        File added = new File(sys32, dll + ".wl_fsr4_added");
        try {
            if (!backup.exists() && !added.exists()) {
                if (dst.isFile()) java.nio.file.Files.copy(dst.toPath(), backup.toPath());
                else if (!added.createNewFile()) throw new IOException("Could not record new DLL");
            }
            if (!copyAssetIfPresent(assets, "fsr4_bridge/" + dll, dst, buffer))
                throw new IOException("Could not stage bridge DLL");
        } catch (IOException error) {
            throw new IllegalStateException("Could not safely install " + dll, error);
        }
    }

    static void installBridgeDlls(Context context, File winePrefixDir, boolean includeNvidiaSpoofDlls) {
        File sys32 = new File(winePrefixDir, "drive_c/windows/system32");
        if (!sys32.isDirectory()) sys32.mkdirs();
        File marker = new File(sys32, BRIDGE_MARKER);
        try {
            // Record partial installations too, so turning Off can restore them after a failed copy.
            if (!marker.exists() && !marker.createNewFile()) throw new IOException("Could not record bridge installation");
        } catch (IOException error) { throw new IllegalStateException(error); }
        AssetManager am = context.getAssets();
        byte[] buf = new byte[65536];
        for (String dll : XESS_FSR_BRIDGE_DLLS) stageBridgeDll(am, sys32, dll, buf);
        for (String dll : NGX_CORE_BRIDGE_DLLS) stageBridgeDll(am, sys32, dll, buf);
        for (String dll : XESS_OFFICIAL_DLLS) {
            File dst = new File(sys32, dll);
            if (!dst.isFile() || dst.length() != XESS_OFFICIAL_DLL_SIZE) stageBridgeDll(am, sys32, dll, buf);
        }
        if (includeNvidiaSpoofDlls) {
            for (String dll : NVIDIA_SPOOF_DLLS) stageBridgeDll(am, sys32, dll, buf);
        } else {
            restoreDllList(sys32, NVIDIA_SPOOF_DLLS);
        }
    }

    private static final byte[] WINE_BUILTIN_SIG =
            "Wine builtin DLL\0".getBytes(StandardCharsets.US_ASCII);

    /**
     * Stages Wine-builtin-stamped copies of our XeSS / FSR 2 / FSR 3 / FidelityFX bridge DLLs
     * into <imageFs>/usr/lib/fsr4_builtin/{x86_64-windows,aarch64-windows,.}/ so WINEDLLPATH +
     * WINEDLLOVERRIDES="<dll>=b,n" overrides game-local copies without editing game folders.
     */
    private static File installBuiltinOverrideDlls(Context context, ImageFs imageFs) {
        File root = getBuiltinDir(imageFs);
        File[] archDirs = new File[] {
            new File(root, "x86_64-windows"),
            new File(root, "aarch64-windows"),
            root,
        };
        for (File d : archDirs) d.mkdirs();

        AssetManager am = context.getAssets();
        for (String dll : XESS_FSR_BRIDGE_DLLS) {
            byte[] peBytes = readAssetBytes(am, "fsr4_bridge/" + dll);
            if (peBytes == null || peBytes.length < 0x80) continue;
            if (peBytes[0] == 'M' && peBytes[1] == 'Z') {
                int eLfanew = (peBytes[0x3C] & 0xFF)
                        | ((peBytes[0x3D] & 0xFF) << 8)
                        | ((peBytes[0x3E] & 0xFF) << 16)
                        | ((peBytes[0x3F] & 0xFF) << 24);
                if (eLfanew >= 0x40 + WINE_BUILTIN_SIG.length && eLfanew < peBytes.length) {
                    System.arraycopy(WINE_BUILTIN_SIG, 0, peBytes, 0x40, WINE_BUILTIN_SIG.length);
                }
            }
            for (File d : archDirs) {
                writeBytesAtomic(peBytes, new File(d, dll));
            }
        }
        return root;
    }

    private static byte[] readAssetBytes(AssetManager am, String assetPath) {
        try (InputStream in = am.open(assetPath)) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(131072);
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        } catch (IOException ignored) {
            return null;
        }
    }

    private static boolean writeBytesAtomic(byte[] data, File dst) {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(parent, dst.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
        } catch (IOException e) {
            tmp.delete();
            return false;
        }
        if (!tmp.renameTo(dst)) {
            tmp.delete();
            return false;
        }
        return true;
    }

    private static int syncNpuAssets(Context context, File dstRoot) {
        int count = 0;
        byte[] buf = new byte[65536];

        // 1. Sync APK-bundled assets/fsr4/ (built-in AMD FSR 4.0.2 INT8 + GPU FSR 3.1 + QAIRT HTP skels)
        // Always refresh .spv shaders whenever SHADER_PACK_VERSION changes so upgraded APKs never
        // keep stale pre-fix shaders on disk.
        File verMarker = new File(dstRoot, ".wl_fsr_pack_ver");
        String installedVer = verMarker.isFile() ? FileUtils.readString(verMarker) : null;
        boolean forceRefreshShaders = installedVer == null || !SHADER_PACK_VERSION.equals(installedVer.trim());

        AssetManager am = context.getAssets();
        for (String rel : QNN_NPU_FILES) {
            File dst = new File(dstRoot, rel);
            boolean needCopy = !dst.isFile()
                    || (forceRefreshShaders && (rel.endsWith(".spv") || rel.endsWith(".wpack") || rel.endsWith(".bin")));
            if (needCopy && copyAssetIfPresent(am, "fsr4/" + rel, dst, buf)) {
                if (rel.endsWith(".so")) FileUtils.chmod(dst, 0755);
                count++;
            }
        }
        if (forceRefreshShaders) {
            FileUtils.writeString(verMarker, SHADER_PACK_VERSION + "\n");
        }

        // 2. Check user runtime folders on device storage (overrides/supplements APK assets)
        File[] extCandidates = new File[] {
            new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "fsr4_npu"),
            new File(Environment.getExternalStorageDirectory(), "Winlator/fsr4_npu"),
            new File(context.getExternalFilesDir(null), "fsr4_npu"),
        };
        for (File srcRoot : extCandidates) {
            if (srcRoot == null || !srcRoot.isDirectory()) continue;
            for (String rel : QNN_NPU_FILES) {
                File src = new File(srcRoot, rel);
                if (!src.isFile()) continue;
                File dst = new File(dstRoot, rel);
                if (!dst.isFile() || dst.length() != src.length() || src.lastModified() > dst.lastModified()) {
                    if (copyFileAtomic(src, dst, buf)) {
                        if (rel.endsWith(".so")) FileUtils.chmod(dst, 0755);
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private static boolean copyAssetIfPresent(AssetManager am, String assetPath, File dst, byte[] buf) {
        try (InputStream in = am.open(assetPath)) {
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            File tmp = new File(parent, dst.getName() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            if (!tmp.renameTo(dst)) {
                tmp.delete();
                return false;
            }
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }

    private static boolean copyFileAtomic(File src, File dst, byte[] buf) {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(parent, dst.getName() + ".tmp");
        try (InputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(tmp)) {
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        } catch (IOException e) {
            tmp.delete();
            return false;
        }
        if (!tmp.renameTo(dst)) {
            tmp.delete();
            return false;
        }
        return true;
    }

    private static void appendColonEnv(EnvVars envVars, String key, String item) {
        String cur = envVars.get(key);
        if (cur == null || cur.isEmpty()) {
            envVars.put(key, item);
            return;
        }
        for (String p : cur.split(":")) {
            if (p.equals(item)) return;
        }
        envVars.put(key, cur + ":" + item);
    }

    private static void prependColonEnv(EnvVars envVars, String key, String item) {
        String cur = envVars.get(key);
        if (cur == null || cur.isEmpty()) {
            envVars.put(key, item);
            return;
        }
        for (String p : cur.split(":")) {
            if (p.equals(item)) return;
        }
        envVars.put(key, item + ":" + cur);
    }

    private static void removeLayerFromEnv(EnvVars envVars, String layerName) {
        String cur = envVars.get("VK_INSTANCE_LAYERS");
        if (cur == null || cur.isEmpty()) return;
        StringBuilder sb = new StringBuilder();
        for (String p : cur.split(":")) {
            if (p.isEmpty() || p.equals(layerName)) continue;
            if (sb.length() > 0) sb.append(':');
            sb.append(p);
        }
        if (sb.length() > 0) envVars.put("VK_INSTANCE_LAYERS", sb.toString());
        else envVars.remove("VK_INSTANCE_LAYERS");
    }

    private static void appendSemicolonEnv(EnvVars envVars, String key, String items) {
        String cur = envVars.get(key);
        if (cur == null || cur.isEmpty()) {
            envVars.put(key, items);
        } else if (!cur.contains("amd_fidelityfx_vk=")) {
            envVars.put(key, cur + ";" + items);
        }
    }

    private static void appendDxvkConfig(EnvVars envVars, String extra) {
        String cur = envVars.get("DXVK_CONFIG");
        if (cur == null || cur.isEmpty()) envVars.put("DXVK_CONFIG", extra);
        else envVars.put("DXVK_CONFIG", cur + "; " + extra);
    }
}
