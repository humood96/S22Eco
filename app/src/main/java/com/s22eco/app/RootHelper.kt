package com.s22eco.app

import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object RootHelper {

    suspend fun applyProfile(profile: PowerProfile): CommandResult = withContext(Dispatchers.IO) {
        if (!Shell.getShell().isRoot) {
            return@withContext CommandResult(false, "NO_ROOT")
        }
        val cmds = mutableListOf<String>()
        profile.p0Freq?.let {
            cmds += "echo $it > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq"
        }
        cmds += "echo ${profile.p4Freq} > /sys/devices/system/cpu/cpufreq/policy4/scaling_max_freq"
        cmds += "echo ${profile.p7Freq} > /sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq"
        if (profile == PowerProfile.STOCK) {
            cmds += "echo 0 > /sys/class/kgsl/kgsl-3d0/max_pwrlevel"
        }
        val res = Shell.cmd(*cmds.toTypedArray()).exec()
        CommandResult(res.isSuccess, res.out.joinToString("\n"))
    }

    suspend fun readStatus(): StatusSnapshot = withContext(Dispatchers.IO) {
        if (!Shell.getShell().isRoot) {
            return@withContext StatusSnapshot(isRoot = false)
        }
        val res = Shell.cmd(
            "echo \"P0=\$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null)\"",
            "echo \"P4=\$(cat /sys/devices/system/cpu/cpufreq/policy4/scaling_max_freq 2>/dev/null)\"",
            "echo \"P7=\$(cat /sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq 2>/dev/null)\"",
            "echo \"GPU_PWR=\$(cat /sys/class/kgsl/kgsl-3d0/max_pwrlevel 2>/dev/null)\"",
            "echo \"GPU_MAX=\$(cat /sys/class/kgsl/kgsl-3d0/devfreq/max_freq 2>/dev/null)\"",
            "echo \"CYCLE=\$(cat /sys/class/power_supply/battery/battery_cycle 2>/dev/null)\"",
            "echo \"LOW_PWR=\$(settings get global low_power 2>/dev/null)\"",
            "echo \"RENDERER=\$(getprop debug.hwui.renderer 2>/dev/null)\"",
            "echo \"BAT_LVL=\$(cat /sys/class/power_supply/battery/capacity 2>/dev/null)\"",
            "echo \"BAT_TEMP=\$(cat /sys/class/power_supply/battery/temp 2>/dev/null)\"",
            "echo \"BAT_PROT=\$(dumpsys battery 2>/dev/null | grep -oE 'protection:[0-9]+' | tail -n 1 | cut -d: -f2)\""
        ).exec()

        val map = mutableMapOf<String, String>()
        for (line in res.out) {
            val idx = line.indexOf('=')
            if (idx > 0) {
                map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            }
        }
        val p7 = map["P7"]?.toLongOrNull()
        StatusSnapshot(
            isRoot = true,
            policy0 = map["P0"]?.toLongOrNull(),
            policy4 = map["P4"]?.toLongOrNull(),
            policy7 = p7,
            gpuMaxPwrLevel = map["GPU_PWR"]?.toIntOrNull(),
            gpuDevfreqMax = map["GPU_MAX"]?.toLongOrNull(),
            lowPower = map["LOW_PWR"] == "1",
            renderer = map["RENDERER"]?.takeIf { it.isNotEmpty() },
            batteryLevel = map["BAT_LVL"]?.toIntOrNull(),
            batteryTempC = map["BAT_TEMP"]?.toIntOrNull()?.let { it / 10f },
            batteryCycles = map["CYCLE"]?.toIntOrNull(),
            batteryProtection = map["BAT_PROT"]?.toIntOrNull(),
            activeProfile = detectProfile(p7)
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
        val res = Shell.cmd(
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
