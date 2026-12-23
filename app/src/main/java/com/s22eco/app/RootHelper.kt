package com.s22eco.app

import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object RootHelper {

    @Volatile
    private var cachedProfile: DeviceProfile? = null

    private fun buildProbeScript(): String = """
        echo "MODEL=$(getprop ro.product.model)"
        echo "DEVICE=$(getprop ro.product.device)"
        echo "SOC=$(getprop ro.soc.model)"
        echo "HW=$(getprop ro.hardware)"
        echo "PLAT=$(getprop ro.board.platform)"
        echo "CHIP=$(getprop ro.hardware.chipname)"
        POLS=""
        for d in /sys/devices/system/cpu/cpufreq/policy*; do
          if [ -d "${'$'}d" ]; then POLS="${'$'}POLS ${'$'}{d##*/}"; fi
        done
        echo "POLICIES=${'$'}POLS"
        for p in ${'$'}POLS; do
          echo "AVAIL_${'$'}{p}=$(cat /sys/devices/system/cpu/cpufreq/${'$'}p/scaling_available_frequencies 2>/dev/null | tr '\r\n' '  ')"
          echo "HWMAX_${'$'}{p}=$(cat /sys/devices/system/cpu/cpufreq/${'$'}p/cpuinfo_max_freq 2>/dev/null)"
        done
        if [ -f /sys/class/kgsl/kgsl-3d0/max_pwrlevel ]; then
          echo "GPU_BACKEND=KGSL"
          echo "GPU_PATH=/sys/class/kgsl/kgsl-3d0"
          echo "GPU_NUM=$(cat /sys/class/kgsl/kgsl-3d0/num_pwrlevels 2>/dev/null)"
          echo "GPU_AVAIL=$(cat /sys/class/kgsl/kgsl-3d0/gpu_available_frequencies 2>/dev/null | tr '\r\n' '  ')"
        elif [ -f /sys/kernel/gpu/gpu_max_clock ]; then
          echo "GPU_BACKEND=EXYNOS_SYSFS"
          echo "GPU_PATH=/sys/kernel/gpu"
          echo "GPU_AVAIL=$(cat /sys/kernel/gpu/gpu_freq_table 2>/dev/null | tr '\r\n' '  ')"
        else
          GDF=$(ls /sys/class/devfreq/*sgpu*/max_freq /sys/class/devfreq/*gpu*/max_freq /sys/devices/platform/*sgpu*/devfreq/*/max_freq 2>/dev/null | head -n 1)
          if [ -n "${'$'}GDF" ]; then
            GDIR=$(dirname "${'$'}GDF")
            echo "GPU_BACKEND=DEVFREQ"
            echo "GPU_PATH=${'$'}GDIR"
            echo "GPU_AVAIL=$(cat "${'$'}GDIR/available_frequencies" 2>/dev/null | tr '\r\n' '  ')"
          else
            echo "GPU_BACKEND=NONE"
          fi
        fi
    """.trimIndent()

    private fun getOrReadProfile(): DeviceProfile {
        cachedProfile?.let { return it }
        val res = Shell.cmd(buildProbeScript()).exec()
        val parsed = DeviceDetector.parseFromProbe(res.out.joinToString("\n"))
        if (res.out.isNotEmpty()) {
            cachedProfile = parsed
        }
        return parsed
    }

    private fun buildApplyCommands(profile: DeviceProfile, target: ProfileTargets): List<String> {
        val cmds = mutableListOf<String>()

        target.policy0Khz?.let {
            cmds += "if [ -f /sys/devices/system/cpu/cpufreq/${profile.littlePolicy}/scaling_max_freq ]; then echo $it > /sys/devices/system/cpu/cpufreq/${profile.littlePolicy}/scaling_max_freq; fi"
        }
        profile.midPolicy.takeIf { it.isNotBlank() }?.let { mid ->
            target.policy4Khz?.let {
                cmds += "if [ -f /sys/devices/system/cpu/cpufreq/$mid/scaling_max_freq ]; then echo $it > /sys/devices/system/cpu/cpufreq/$mid/scaling_max_freq; fi"
            }
        }
        target.policy7Khz?.let {
            cmds += "if [ -f /sys/devices/system/cpu/cpufreq/${profile.bigPolicy}/scaling_max_freq ]; then echo $it > /sys/devices/system/cpu/cpufreq/${profile.bigPolicy}/scaling_max_freq; fi"
        }

        when (profile.gpuBackend) {
            GpuBackend.KGSL -> {
                val rawLvl = target.gpuStep?.pwrLevelIndex ?: target.gpuPwrLevelFallback
                val lvl = if (rawLvl != null && profile.numPwrLevels > 0) {
                    rawLvl.coerceIn(0, profile.numPwrLevels - 1)
                } else {
                    rawLvl
                }
                lvl?.let {
                    cmds += "if [ -f /sys/class/kgsl/kgsl-3d0/max_pwrlevel ]; then echo $it > /sys/class/kgsl/kgsl-3d0/max_pwrlevel; fi"
                }
                target.gpuStep?.let { step ->
                    cmds += "if [ -f /sys/class/kgsl/kgsl-3d0/devfreq/max_freq ]; then echo ${step.freqHz} > /sys/class/kgsl/kgsl-3d0/devfreq/max_freq; fi"
                }
            }
            GpuBackend.EXYNOS_SYSFS -> {
                target.gpuStep?.let { step ->
                    cmds += "if [ -f /sys/kernel/gpu/gpu_max_clock ]; then echo ${step.raw} > /sys/kernel/gpu/gpu_max_clock; fi"
                }
            }
            GpuBackend.DEVFREQ -> {
                target.gpuStep?.let { step ->
                    cmds += "if [ -f \"${profile.gpuPath}/max_freq\" ]; then echo ${step.raw} > \"${profile.gpuPath}/max_freq\"; fi"
                }
            }
            GpuBackend.NONE -> Unit
        }
        return cmds
    }

    suspend fun applyProfile(profile: PowerProfile): CommandResult = withContext(Dispatchers.IO) {
        if (!Shell.getShell().isRoot) {
            return@withContext CommandResult(false, "NO_ROOT")
        }
        val dp = getOrReadProfile()
        val target = when (profile) {
            PowerProfile.ECO -> dp.eco
            PowerProfile.MAX_ECO -> dp.maxEco
            PowerProfile.STOCK -> dp.stock
        }
        val cmds = buildApplyCommands(dp, target)
        if (cmds.isEmpty()) {
            return@withContext CommandResult(false, "NO_TARGETS")
        }
        val res = Shell.cmd(*cmds.toTypedArray()).exec()
        CommandResult(res.isSuccess, res.out.joinToString("\n"))
    }

    suspend fun readStatus(): StatusSnapshot = withContext(Dispatchers.IO) {
        if (!Shell.getShell().isRoot) {
            return@withContext StatusSnapshot(isRoot = false)
        }
        val dp = getOrReadProfile()
        val cmds = mutableListOf(
            "echo \"P0=\$(cat /sys/devices/system/cpu/cpufreq/${dp.littlePolicy}/scaling_max_freq 2>/dev/null)\"",
            "echo \"P7=\$(cat /sys/devices/system/cpu/cpufreq/${dp.bigPolicy}/scaling_max_freq 2>/dev/null)\"",
            "echo \"CYCLE=\$(cat /sys/class/power_supply/battery/battery_cycle 2>/dev/null)\"",
            "echo \"LOW_PWR=\$(settings get global low_power 2>/dev/null)\"",
            "echo \"RENDERER=\$(getprop debug.hwui.renderer 2>/dev/null)\"",
            "echo \"BAT_LVL=\$(cat /sys/class/power_supply/battery/capacity 2>/dev/null)\"",
            "echo \"BAT_TEMP=\$(cat /sys/class/power_supply/battery/temp 2>/dev/null)\"",
            "echo \"BAT_PROT=\$(dumpsys battery 2>/dev/null | grep -oE 'protection:[0-9]+' | tail -n 1 | cut -d: -f2)\""
        )
        dp.midPolicy.takeIf { it.isNotBlank() }?.let { mid ->
            cmds += "echo \"P4=\$(cat /sys/devices/system/cpu/cpufreq/$mid/scaling_max_freq 2>/dev/null)\""
        }
        when (dp.gpuBackend) {
            GpuBackend.KGSL -> {
                cmds += "echo \"GPU_PWR=\$(cat /sys/class/kgsl/kgsl-3d0/max_pwrlevel 2>/dev/null)\""
                cmds += "echo \"GPU_MAX=\$(cat /sys/class/kgsl/kgsl-3d0/devfreq/max_freq 2>/dev/null)\""
            }
            GpuBackend.EXYNOS_SYSFS -> {
                cmds += "echo \"GPU_MAX=\$(cat /sys/kernel/gpu/gpu_max_clock 2>/dev/null)\""
            }
            GpuBackend.DEVFREQ -> {
                cmds += "echo \"GPU_MAX=\$(cat \"${dp.gpuPath}/max_freq\" 2>/dev/null)\""
            }
            GpuBackend.NONE -> Unit
        }

        val res = Shell.cmd(*cmds.toTypedArray()).exec()
        val map = mutableMapOf<String, String>()
        for (line in res.out) {
            val idx = line.indexOf('=')
            if (idx > 0) {
                map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            }
        }
        val p7 = map["P7"]?.toLongOrNull()
        val activeProfile = when {
            dp.eco.policy7Khz != null && p7 == dp.eco.policy7Khz -> PowerProfile.ECO
            dp.maxEco.policy7Khz != null && p7 == dp.maxEco.policy7Khz -> PowerProfile.MAX_ECO
            dp.stock.policy7Khz != null && p7 == dp.stock.policy7Khz -> PowerProfile.STOCK
            else -> null
        }

        StatusSnapshot(
            isRoot = true,
            policy0 = map["P0"]?.toLongOrNull(),
            policy4 = map["P4"]?.toLongOrNull(),
            policy7 = p7,
            gpuMaxPwrLevel = map["GPU_PWR"]?.toIntOrNull(),
            gpuDevfreqMax = map["GPU_MAX"]?.toLongOrNull()?.let { DeviceDetector.normalizeToHz(it) },
            lowPower = map["LOW_PWR"] == "1",
            renderer = map["RENDERER"]?.takeIf { it.isNotEmpty() },
            batteryLevel = map["BAT_LVL"]?.toIntOrNull(),
            batteryTempC = map["BAT_TEMP"]?.toIntOrNull()?.let { it / 10f },
            batteryCycles = map["CYCLE"]?.toIntOrNull(),
            batteryProtection = map["BAT_PROT"]?.toIntOrNull(),
            activeProfile = activeProfile,
            deviceProfile = dp
        )
    }

    suspend fun readAppStates(apps: List<ManagedApp>): Map<String, AppRuntimeState> =
        withContext(Dispatchers.IO) {
            if (!Shell.getShell().isRoot || apps.isEmpty()) return@withContext emptyMap()
            val cmds = apps.filter { isValidPackageName(it.packageName) }.flatMap { app ->
                val uid = app.userId
                val pkg = app.packageName
                listOf(
                    "echo \"__APP__:$uid:$pkg\"",
                    "echo \"__B__:\$(am get-standby-bucket --user $uid $pkg 2>/dev/null | head -n 1)\"",
                    "echo \"__O__:\$(cmd appops get --user $uid $pkg RUN_ANY_IN_BACKGROUND 2>/dev/null | head -n 2 | tr '\\n' ' ')\""
                )
            }
            val res = Shell.cmd(*cmds.toTypedArray()).exec()
            val out = mutableMapOf<String, AppRuntimeState>()
            val opRegex = Regex("\\b(ignore|allow|deny|default|foreground)\\b")

            var key: String? = null
            var bucket: Int? = null
            var op: String? = null

            fun flush() {
                key?.let {
                    out[it] = AppRuntimeState(
                        bucket = bucket,
                        runAnyInBg = op,
                        isAvailable = bucket != null || op != null
                    )
                }
            }

            for (raw in res.out) {
                val line = raw.trim()
                when {
                    line.startsWith("__APP__:") -> {
                        flush()
                        key = line.removePrefix("__APP__:")
                        bucket = null
                        op = null
                    }
                    line.startsWith("__B__:") -> {
                        bucket = line.removePrefix("__B__:").trim().toIntOrNull()
                    }
                    line.startsWith("__O__:") -> {
                        op = opRegex.find(line.removePrefix("__O__:")).let { it?.value }
                    }
                }
            }
            flush()
            out
        }

    suspend fun setAppRestriction(
        userId: Int,
        packageName: String,
        restrict: Boolean
    ): CommandResult = withContext(Dispatchers.IO) {
        if (!Shell.getShell().isRoot) return@withContext CommandResult(false, "NO_ROOT")
        val pkg = packageName.trim()
        if (!isValidPackageName(pkg)) return@withContext CommandResult(false, "INVALID_PKG")
        val bucket = if (restrict) "restricted" else "active"
        val op = if (restrict) "ignore" else "allow"
        val res = Shell.cmd(
            "am set-standby-bucket --user $userId $pkg $bucket",
            "cmd appops set --user $userId $pkg RUN_ANY_IN_BACKGROUND $op"
        ).exec()
        CommandResult(res.isSuccess, res.out.joinToString("\n"))
    }

    suspend fun readDiagnostics(): CommandResult = withContext(Dispatchers.IO) {
        if (!Shell.getShell().isRoot) return@withContext CommandResult(false, "NO_ROOT")
        val dp = getOrReadProfile()
        val res = Shell.cmd(
            "echo '=== DEVICE ==='",
            "echo 'Model: ${dp.marketingName} (${dp.modelCode})'",
            "echo 'SoC: ${dp.socName}'",
            "echo 'GPU: ${dp.gpuBackend} (${dp.gpuPath})'",
            "echo '=== BATTERY ==='",
            "dumpsys batterystats | grep -E 'Time on battery|Cellular kernel active|Cellular Sleep time|Cellular data received|Cellular data sent' | head -n 10",
            "echo '=== WAKELOCKS ==='",
            "dumpsys batterystats | grep -E -A 10 'All partial wake locks:'",
            "echo '=== KERNEL ==='",
            "dumpsys batterystats | grep -E -A 8 'All kernel wake locks:'"
        ).exec()
        CommandResult(res.isSuccess || res.out.isNotEmpty(), res.out.joinToString("\n"))
    }

    suspend fun resetBatteryStats(): CommandResult = withContext(Dispatchers.IO) {
        if (!Shell.getShell().isRoot) return@withContext CommandResult(false, "NO_ROOT")
        val res = Shell.cmd("dumpsys batterystats --reset").exec()
        CommandResult(res.isSuccess, res.out.joinToString("\n"))
    }
}
