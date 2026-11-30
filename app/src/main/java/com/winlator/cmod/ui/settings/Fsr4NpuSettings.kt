package com.winlator.cmod.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.winlator.cmod.core.Fsr4NpuManager
import kotlin.math.roundToInt

private const val PRIMARY_OFF = "off"
private const val PRIMARY_FSR3_GPU = "fsr3_gpu"
private const val PRIMARY_XESS3_GPU = "xess3_gpu"
private const val PRIMARY_FSR4_0_NPU = "fsr4_0_npu"
private const val PRIMARY_FSR4_1_NPU = "fsr4_1_npu"
private const val PRIMARY_FSR4_1_GPU = "fsr4_1_gpu"

private val primaryBackendEntries = linkedMapOf(
    PRIMARY_OFF to "Off (Normal Device \u2014 No Spoof)",
    PRIMARY_FSR3_GPU to "FSR 3.1 (GPU \u2022 Safe Default)",
    PRIMARY_XESS3_GPU to "XeSS 3.0 DP4a (GPU \u2022 Official Intel SDK)",
    PRIMARY_FSR4_0_NPU to "FSR 4.0.2 INT8 (Hexagon NPU)",
    PRIMARY_FSR4_1_NPU to "FSR 4.1.2 INT8 (Hexagon NPU)",
    PRIMARY_FSR4_1_GPU to "FSR 4.1.2 INT8 (Adreno GPU DP4a)"
)

private const val FSR4_VER_402 = "402"
private const val FSR4_VER_412_LITE = "412_lite"
private const val FSR4_VER_412_FULL = "412_full"

private val fsr4VersionEntries = linkedMapOf(
    FSR4_VER_402 to "FSR 4.0.2 (INT8)",
    FSR4_VER_412_LITE to "FSR 4.1.2 Lite (Recommended for Mobile)",
    FSR4_VER_412_FULL to "FSR 4.1.2 Full (28-Pass INT8)"
)

private const val TARGET_NPU = "npu"
private const val TARGET_GPU = "gpu"

private val fsr4TargetEntries = linkedMapOf(
    TARGET_GPU to "Adreno GPU (Zero NPU Handoff / Low Latency)",
    TARGET_NPU to "Hexagon HTP NPU (Offload GPU Power)"
)

private val npuSyncEntries = linkedMapOf(
    Fsr4NpuManager.SYNC_SYNC to "Sync (Low Latency \u2022 Same Frame)",
    Fsr4NpuManager.SYNC_ASYNC to "Async (Pipelined \u2022 Higher Throughput)"
)

private val fsr4HookModeEntries = linkedMapOf(
    Fsr4NpuManager.MODE_DLSS to "DLSS + XeSS + FSR (NVIDIA RTX 2060 Spoof)",
    Fsr4NpuManager.MODE_XESS_FSR to "XeSS / FSR 2 / FSR 3 (No GPU Spoof)",
    Fsr4NpuManager.MODE_AUTO to "Auto (DLSS + XeSS + FSR, RTX 2060 Spoof)",
    Fsr4NpuManager.MODE_NATIVE to "Native FSR 4 + XeSS/FSR (AMD RDNA 4 Spoof)",
    Fsr4NpuManager.MODE_ULTRAPERF to "Ultra Performance (3\u00d7, RTX 2060 Spoof)"
)

private val fsr4PowerEntries = linkedMapOf(
    Fsr4NpuManager.POWER_TURBO to "Turbo (Recommended)",
    Fsr4NpuManager.POWER_BURST to "Burst (Max Clock)",
    Fsr4NpuManager.POWER_BALANCED to "Balanced",
    Fsr4NpuManager.POWER_LOW to "Low Power"
)

private fun toPrimaryId(normMode: String, normBackend: String): String {
    if (normMode == Fsr4NpuManager.MODE_OFF) return PRIMARY_OFF
    return when (normBackend) {
        Fsr4NpuManager.BACKEND_FSR3_GPU -> PRIMARY_FSR3_GPU
        Fsr4NpuManager.BACKEND_XESS3_GPU -> PRIMARY_XESS3_GPU
        Fsr4NpuManager.BACKEND_FSR4_0_NPU -> PRIMARY_FSR4_0_NPU
        Fsr4NpuManager.BACKEND_FSR4_1_LITE_NPU,
        Fsr4NpuManager.BACKEND_FSR4_1_FULL_NPU -> PRIMARY_FSR4_1_NPU
        Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU,
        Fsr4NpuManager.BACKEND_FSR4_1_FULL_GPU -> PRIMARY_FSR4_1_GPU
        else -> PRIMARY_FSR4_1_GPU
    }
}

private fun toFsr4Version(normBackend: String): String = when (normBackend) {
    Fsr4NpuManager.BACKEND_FSR4_0_NPU -> FSR4_VER_402
    Fsr4NpuManager.BACKEND_FSR4_1_FULL_NPU,
    Fsr4NpuManager.BACKEND_FSR4_1_FULL_GPU -> FSR4_VER_412_FULL
    else -> FSR4_VER_412_LITE
}

private fun combineFsr4Backend(version: String, target: String): String = when (version) {
    FSR4_VER_402 -> if (target == TARGET_GPU) Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU else Fsr4NpuManager.BACKEND_FSR4_0_NPU
    FSR4_VER_412_FULL -> if (target == TARGET_NPU) Fsr4NpuManager.BACKEND_FSR4_1_FULL_NPU else Fsr4NpuManager.BACKEND_FSR4_1_FULL_GPU
    else -> if (target == TARGET_NPU) Fsr4NpuManager.BACKEND_FSR4_1_LITE_NPU else Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU
}

/** Shared Multi-Backend Upscaler settings card (FSR 3.1 / XeSS 3.0 DP4a / FSR 4.0.2 & 4.1.2 GPU+NPU). */
@Composable
fun Fsr4NpuSettingsCard(
    mode: String,
    power: String,
    engine: String = Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU,
    npuSync: String = Fsr4NpuManager.SYNC_ASYNC,
    sharpnessPct: Int = Fsr4NpuManager.DEFAULT_SHARPNESS_PCT,
    onModeChanged: (String) -> Unit,
    onPowerChanged: (String) -> Unit,
    onEngineChanged: (String) -> Unit = {},
    onNpuSyncChanged: (String) -> Unit = {},
    onSharpnessChanged: (Int) -> Unit = {},
) {
    val normMode = Fsr4NpuManager.normalizeMode(mode)
    val normPower = Fsr4NpuManager.normalizePower(power)
    val normBackend = Fsr4NpuManager.normalizeEngine(engine)
    val normSync = Fsr4NpuManager.normalizeNpuSync(npuSync)
    val normSharp = Fsr4NpuManager.normalizeSharpnessPct(sharpnessPct)

    val primaryId = toPrimaryId(normMode, normBackend)
    val enabled = normMode != Fsr4NpuManager.MODE_OFF
    val isFsr4 = Fsr4NpuManager.isFsr4Backend(normBackend)
    val isNpu = Fsr4NpuManager.isNpuBackend(normBackend)
    val isXess3 = normBackend == Fsr4NpuManager.BACKEND_XESS3_GPU
    val nvidiaSpoofOn = Fsr4NpuManager.usesNvidiaSpoof(normMode)

    val description = when {
        !enabled ->
            "Normal device mode \u2014 upscaler bridge disabled, no GPU spoofing, and original Wine prefix restored."
        isXess3 ->
            "Official Intel XeSS 3.0 SDK DP4a on Adreno GPU (Vulkan & DX12). Falls back safely to FSR 3.1 GPU if unsupported."
        normBackend == Fsr4NpuManager.BACKEND_FSR3_GPU ->
            "AMD FSR 3.1 temporal upscaling directly on Adreno GPU (0 NPU W, zero handoff latency)."
        normBackend == Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU ->
            "AMD FSR 4.1.2 Lite INT8 pure Vulkan DP4a compute on Adreno GPU \u2014 zero NPU handoff, classic descriptors."
        normBackend == Fsr4NpuManager.BACKEND_FSR4_1_FULL_GPU ->
            "AMD FSR 4.1.2 Full INT8 28-pass Vulkan DP4a on Adreno GPU (falls back to Lite GPU / FSR 3.1 if unsupported)."
        normBackend == Fsr4NpuManager.BACKEND_FSR4_1_LITE_NPU ->
            "AMD FSR 4.1.2 Lite INT8 on Hexagon HTP v81 NPU (on-device QNN compile, Sync or Async)."
        normBackend == Fsr4NpuManager.BACKEND_FSR4_1_FULL_NPU ->
            "AMD FSR 4.1.2 Full INT8 on Hexagon HTP v81 NPU (uses optional BananaNative v81 pack; falls back to Lite NPU)."
        else ->
            "AMD FSR 4.0.2 INT8 on Hexagon HTP v81 NPU with audited UV/MV/AA fixes (Sync or Async)."
    }

    SettingsCard {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                "Multi-Backend Upscaler (DLSS / XeSS / FSR)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        SettingsDivider()
        SettingMappedChoice(
            label = "Upscaler Backend",
            selectedId = primaryId,
            entries = primaryBackendEntries,
            onSelectedId = { chosen ->
                if (chosen == PRIMARY_OFF) {
                    onModeChanged(Fsr4NpuManager.MODE_OFF)
                } else {
                    if (!enabled) onModeChanged(Fsr4NpuManager.MODE_DLSS)
                    val newBackend = when (chosen) {
                        PRIMARY_FSR3_GPU -> Fsr4NpuManager.BACKEND_FSR3_GPU
                        PRIMARY_XESS3_GPU -> Fsr4NpuManager.BACKEND_XESS3_GPU
                        PRIMARY_FSR4_0_NPU -> Fsr4NpuManager.BACKEND_FSR4_0_NPU
                        PRIMARY_FSR4_1_NPU ->
                            if (normBackend == Fsr4NpuManager.BACKEND_FSR4_1_FULL_NPU)
                                Fsr4NpuManager.BACKEND_FSR4_1_FULL_NPU
                            else Fsr4NpuManager.BACKEND_FSR4_1_LITE_NPU
                        PRIMARY_FSR4_1_GPU ->
                            if (normBackend == Fsr4NpuManager.BACKEND_FSR4_1_FULL_GPU)
                                Fsr4NpuManager.BACKEND_FSR4_1_FULL_GPU
                            else Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU
                        else -> Fsr4NpuManager.BACKEND_FSR4_1_LITE_GPU
                    }
                    onEngineChanged(newBackend)
                }
            }
        )
        if (enabled) {
            if (isFsr4) {
                val curVer = toFsr4Version(normBackend)
                val curTarget = if (isNpu) TARGET_NPU else TARGET_GPU
                SettingsDivider()
                SettingMappedChoice(
                    label = "FSR 4 Model Version",
                    selectedId = curVer,
                    entries = fsr4VersionEntries,
                    onSelectedId = { v -> onEngineChanged(combineFsr4Backend(v, curTarget)) }
                )
                SettingsDivider()
                SettingMappedChoice(
                    label = "FSR 4 Execution Target",
                    selectedId = curTarget,
                    entries = fsr4TargetEntries,
                    onSelectedId = { t -> onEngineChanged(combineFsr4Backend(curVer, t)) }
                )
            }
            if (isNpu) {
                SettingsDivider()
                SettingMappedChoice(
                    label = "NPU Sync Mode",
                    selectedId = normSync,
                    entries = npuSyncEntries,
                    onSelectedId = { onNpuSyncChanged(Fsr4NpuManager.normalizeNpuSync(it)) }
                )
                SettingsDivider()
                SettingMappedChoice(
                    label = "Hexagon NPU Power Profile",
                    selectedId = normPower,
                    entries = fsr4PowerEntries,
                    onSelectedId = { onPowerChanged(Fsr4NpuManager.normalizePower(it)) }
                )
            }
            if (!isXess3) {
                SettingsDivider()
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "RCAS Sharpness",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            if (normSharp == 0) "Off" else "$normSharp%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = normSharp.toFloat(),
                        onValueChange = { onSharpnessChanged(it.roundToInt().coerceIn(0, 100)) },
                        valueRange = 0f..100f
                    )
                }
            }
            SettingsDivider()
            SettingMappedChoice(
                label = "Game Hook / GPU Spoof",
                selectedId = normMode,
                entries = fsr4HookModeEntries,
                onSelectedId = { onModeChanged(Fsr4NpuManager.normalizeMode(it)) }
            )
            SettingsDivider()
            SettingToggle(
                label = "NVIDIA RTX 2060 / DLSS Spoofing",
                checked = nvidiaSpoofOn,
                onChanged = { enableNvSpoof ->
                    onModeChanged(
                        if (enableNvSpoof) Fsr4NpuManager.MODE_DLSS
                        else Fsr4NpuManager.MODE_XESS_FSR
                    )
                }
            )
        }
    }
}
