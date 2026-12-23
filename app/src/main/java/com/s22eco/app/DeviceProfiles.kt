package com.s22eco.app

import android.os.Build
import java.util.Locale
import kotlin.math.abs

enum class GpuBackend { KGSL, EXYNOS_SYSFS, DEVFREQ, NONE }

data class CpuPolicySpec(
    val name: String,
    val availableKhz: List<Long>,
    val maxKhz: Long?
)

data class GpuStep(
    val raw: String,
    val freqHz: Long,
    val pwrLevelIndex: Int
)

data class ProfileTargets(
    val policy0Khz: Long? = null,
    val policy4Khz: Long? = null,
    val policy7Khz: Long? = null,
    val gpuStep: GpuStep? = null,
    val gpuPwrLevelFallback: Int? = null
)

data class DeviceProfile(
    val modelCode: String = Build.MODEL.orEmpty(),
    val marketingName: String = Build.MODEL.orEmpty(),
    val socCode: String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else "",
    val socName: String = "",
    val isSnapdragon: Boolean = false,
    val isExynos: Boolean = false,
    val isS22Series: Boolean = false,
    val gpuBackend: GpuBackend = GpuBackend.NONE,
    val gpuPath: String = "",
    val littlePolicy: String = "policy0",
    val midPolicy: String = "policy4",
    val bigPolicy: String = "policy7",
    val numPwrLevels: Int = 0,
    val eco: ProfileTargets = ProfileTargets(),
    val maxEco: ProfileTargets = ProfileTargets(),
    val stock: ProfileTargets = ProfileTargets()
)

object DeviceDetector {

    fun parseFromProbe(output: String): DeviceProfile {
        val map = mutableMapOf<String, String>()
        output.lineSequence().forEach { line ->
            val idx = line.indexOf('=')
            if (idx > 0) {
                val k = line.substring(0, idx).trim()
                val v = line.substring(idx + 1).trim()
                map[k] = v
            }
        }

        val model = map["MODEL"].orEmpty().ifBlank { Build.MODEL.orEmpty() }
        val device = map["DEVICE"].orEmpty().ifBlank { Build.DEVICE.orEmpty() }
        val socRaw = listOf(map["SOC"], map["CHIP"], map["PLAT"], map["HW"])
            .filterNotNull()
            .firstOrNull { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
            .orEmpty()
            .ifBlank {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else ""
            }
        val combinedSoc = listOf(map["SOC"], map["CHIP"], map["PLAT"], map["HW"], socRaw)
            .filterNotNull()
            .joinToString(" ")
            .lowercase(Locale.US)

        val isSnapdragon = combinedSoc.contains("sm8450") ||
            combinedSoc.contains("taro") ||
            combinedSoc.contains("qcom") ||
            map["GPU_BACKEND"] == "KGSL"

        val isExynos = combinedSoc.contains("s5e9925") ||
            combinedSoc.contains("exynos2200") ||
            combinedSoc.contains("universal9925") ||
            combinedSoc.contains("exynos")

        val socName = when {
            combinedSoc.contains("sm8450") || combinedSoc.contains("taro") -> "Snapdragon 8 Gen 1 (SM8450)"
            combinedSoc.contains("s5e9925") || combinedSoc.contains("exynos2200") -> "Exynos 2200 (S5E9925)"
            isSnapdragon -> "Snapdragon ($socRaw)"
            isExynos -> "Exynos ($socRaw)"
            else -> socRaw.ifBlank { "Unknown SoC" }
        }

        val (marketingName, isS22) = detectModelName(model, device)

        val policyNames = map["POLICIES"].orEmpty()
            .split(Regex("\\s+"))
            .filter { it.startsWith("policy") }
            .sortedBy { it.removePrefix("policy").toIntOrNull() ?: 99 }

        val policies = policyNames.map { pName ->
            val avail = map["AVAIL_$pName"].orEmpty()
                .split(Regex("\\s+"))
                .mapNotNull { it.toLongOrNull() }
                .filter { it > 0L }
                .distinct()
                .sortedDescending()
            val hwMax = map["HWMAX_$pName"]?.toLongOrNull() ?: avail.firstOrNull()
            CpuPolicySpec(pName, avail, hwMax)
        }

        val little = policies.firstOrNull()
        val big = policies.lastOrNull()?.takeIf { policies.size >= 2 } ?: little
        val mid = when {
            policies.size >= 3 -> policies[1]
            else -> null
        }

        val gpuBackend = when (map["GPU_BACKEND"]) {
            "KGSL" -> GpuBackend.KGSL
            "EXYNOS_SYSFS" -> GpuBackend.EXYNOS_SYSFS
            "DEVFREQ" -> GpuBackend.DEVFREQ
            else -> GpuBackend.NONE
        }
        val gpuPath = map["GPU_PATH"].orEmpty()
        val numPwrLevels = map["GPU_NUM"]?.toIntOrNull() ?: 0
        val gpuSteps = parseGpuSteps(map["GPU_AVAIL"].orEmpty())

        val sm8450 = combinedSoc.contains("sm8450") || combinedSoc.contains("taro")

        val ecoGpu = pickGpuStep(gpuSteps, 0.68, minStepDown = 1)
        val maxEcoMinIdx = ((ecoGpu?.pwrLevelIndex ?: 1) + 1).coerceAtMost(gpuSteps.lastIndex.coerceAtLeast(0))
        val maxEcoGpu = pickGpuStep(gpuSteps, 0.45, minStepDown = maxEcoMinIdx)
        val stockGpu = pickGpuStep(gpuSteps, 1.0, minStepDown = 0)

        val ecoFb = pickGpuFallback(numPwrLevels, 0.45, minLevel = 1)
        val maxEcoFb = pickGpuFallback(numPwrLevels, 0.70, minLevel = ecoFb ?: 1)
        val stockFb = if (gpuBackend == GpuBackend.KGSL) 0 else null

        val eco = ProfileTargets(
            policy0Khz = pickCpuFreq(little, 1.0),
            policy4Khz = pickCpuFreq(mid, 0.82, if (sm8450) listOf(1996800L) else emptyList()),
            policy7Khz = pickCpuFreq(big, 0.75, if (sm8450) listOf(2169600L) else emptyList()),
            gpuStep = ecoGpu,
            gpuPwrLevelFallback = if (ecoGpu == null && gpuBackend == GpuBackend.KGSL) ecoFb else null
        )

        val maxEco = ProfileTargets(
            policy0Khz = pickCpuFreq(little, 0.82),
            policy4Khz = pickCpuFreq(mid, 0.68, if (sm8450) listOf(1651200L) else emptyList()),
            policy7Khz = pickCpuFreq(big, 0.61, if (sm8450) listOf(1728000L) else emptyList()),
            gpuStep = maxEcoGpu,
            gpuPwrLevelFallback = if (maxEcoGpu == null && gpuBackend == GpuBackend.KGSL) maxEcoFb else null
        )

        val stock = ProfileTargets(
            policy0Khz = pickCpuFreq(little, 1.0),
            policy4Khz = pickCpuFreq(mid, 1.0),
            policy7Khz = pickCpuFreq(big, 1.0),
            gpuStep = stockGpu,
            gpuPwrLevelFallback = if (stockGpu == null && gpuBackend == GpuBackend.KGSL) stockFb else null
        )

        return DeviceProfile(
            modelCode = model,
            marketingName = marketingName,
            socCode = socRaw,
            socName = socName,
            isSnapdragon = isSnapdragon,
            isExynos = isExynos,
            isS22Series = isS22,
            gpuBackend = gpuBackend,
            gpuPath = gpuPath,
            littlePolicy = little?.name ?: "policy0",
            midPolicy = mid?.name ?: "policy4",
            bigPolicy = big?.name ?: "policy7",
            numPwrLevels = numPwrLevels,
            eco = eco,
            maxEco = maxEco,
            stock = stock
        )
    }

    private fun detectModelName(model: String, device: String): Pair<String, Boolean> {
        val m = model.uppercase(Locale.US)
        val d = device.lowercase(Locale.US)
        val isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true) || m.startsWith("SM-")
        return when {
            m.startsWith("SM-S901") || (isSamsung && d.startsWith("r0")) -> "Galaxy S22" to true
            m.startsWith("SM-S906") || (isSamsung && d.startsWith("g0")) -> "Galaxy S22+" to true
            m.startsWith("SM-S908") || (isSamsung && d.startsWith("b0")) -> "Galaxy S22 Ultra" to true
            else -> model.ifBlank { "Android Device" } to false
        }
    }

    private fun pickCpuFreq(
        policy: CpuPolicySpec?,
        ratio: Double,
        preferredKhz: List<Long> = emptyList()
    ): Long? {
        if (policy == null) return null
        val avail = policy.availableKhz
        if (avail.isEmpty()) return policy.maxKhz
        if (ratio >= 0.99) return avail.maxOrNull() ?: policy.maxKhz
        for (pref in preferredKhz) {
            if (avail.contains(pref)) return pref
        }
        val max = avail.maxOrNull() ?: return policy.maxKhz
        val target = (max * ratio).toLong()
        return avail.minByOrNull { abs(it - target) }
    }

    private fun parseGpuSteps(raw: String): List<GpuStep> {
        val sorted = raw.split(Regex("\\s+"))
            .mapNotNull { tok ->
                val v = tok.toLongOrNull() ?: return@mapNotNull null
                if (v <= 0L) return@mapNotNull null
                tok to normalizeToHz(v)
            }
            .distinctBy { it.second }
            .sortedByDescending { it.second }
        return sorted.mapIndexed { idx, pair -> GpuStep(pair.first, pair.second, idx) }
    }

    fun normalizeToHz(raw: Long): Long = when {
        raw >= 10_000_000L -> raw
        raw >= 10_000L -> raw * 1_000L
        else -> raw * 1_000_000L
    }

    private fun pickGpuStep(steps: List<GpuStep>, ratio: Double, minStepDown: Int): GpuStep? {
        if (steps.isEmpty()) return null
        if (ratio >= 0.99 || steps.size == 1) return steps.first()
        val maxHz = steps.first().freqHz
        val targetHz = (maxHz * ratio).toLong()
        val best = steps.minByOrNull { abs(it.freqHz - targetHz) } ?: steps.first()
        return if (best.pwrLevelIndex < minStepDown) {
            steps.getOrNull(minStepDown.coerceAtMost(steps.lastIndex)) ?: best
        } else {
            best
        }
    }

    private fun pickGpuFallback(numLevels: Int, ratio: Double, minLevel: Int): Int? {
        if (numLevels <= 1) return if (numLevels == 1) 0 else null
        val last = numLevels - 1
        return (numLevels * ratio).toInt().coerceIn(minLevel.coerceAtMost(last), last)
    }

    fun formatTargetsSummary(targets: ProfileTargets, gpuBackend: GpuBackend, lang: String): String {
        val parts = mutableListOf<String>()
        targets.policy4Khz?.let { parts.add("P4: ${String.format(Locale.US, "%.2f", it / 1_000_000.0)} GHz") }
        targets.policy7Khz?.let { parts.add("P7: ${String.format(Locale.US, "%.2f", it / 1_000_000.0)} GHz") }
        when {
            targets.gpuStep != null -> {
                val mhz = targets.gpuStep.freqHz / 1_000_000L
                val lvl = if (gpuBackend == GpuBackend.KGSL) " (L${targets.gpuStep.pwrLevelIndex})" else ""
                parts.add("GPU: $mhz MHz$lvl")
            }
            targets.gpuPwrLevelFallback != null -> parts.add("GPU: L${targets.gpuPwrLevelFallback}")
        }
        if (parts.isEmpty()) {
            return if (lang == "ar") "بانتظار قراءة ترددات الهاتف" else "Waiting for device probe"
        }
        return parts.joinToString(" • ")
    }
}
