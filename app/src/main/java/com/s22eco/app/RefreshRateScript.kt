package com.s22eco.app

import android.content.Context
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object RefreshRateScript {
    private const val SCRIPT_NAME = "maxhz_custom.sh"
    private const val PID_NAME = "maxhz_custom.pid"

    private const val SCRIPT_CONTENT = """#!/system/bin/sh

# ===== Settings =====
PEAK_HZ="${'$'}{1:-96}.0"
IDLE_HZ="${'$'}{2:-60}.0"
AOD_HZ="${'$'}{3:-10}.0"
LOW_THRESH=24
HIGH_THRESH=30
CHECK_INTERVAL=2
# ====================

settings put global restricted_device_performance 0 >/dev/null 2>&1

current_mode=""

while true; do
    wake_state=${'$'}(dumpsys power | grep -m1 "mWakefulness=" 2>/dev/null)
    case "${'$'}wake_state" in
        *Asleep*|*Dozing*)
            if [ "${'$'}current_mode" != "off" ]; then
                settings put system min_refresh_rate ${'$'}AOD_HZ
                settings put system peak_refresh_rate ${'$'}AOD_HZ
                current_mode="off"
            fi
            ;;
        *)
            bri=${'$'}(settings get system screen_brightness)
            if [ -n "${'$'}bri" ] && [ "${'$'}bri" -eq "${'$'}bri" ] 2>/dev/null; then
                if [ "${'$'}bri" -le "${'$'}LOW_THRESH" ] && [ "${'$'}current_mode" != "fixed" ]; then
                    settings put system min_refresh_rate ${'$'}PEAK_HZ
                    settings put system peak_refresh_rate ${'$'}PEAK_HZ
                    current_mode="fixed"
                elif [ "${'$'}bri" -ge "${'$'}HIGH_THRESH" ] && [ "${'$'}current_mode" != "adaptive" ]; then
                    settings put system min_refresh_rate ${'$'}IDLE_HZ
                    settings put system peak_refresh_rate ${'$'}PEAK_HZ
                    current_mode="adaptive"
                fi
            fi
            ;;
    esac
    sleep ${'$'}CHECK_INTERVAL
done
"""

    private fun scriptFile(context: Context): File = File(context.filesDir, SCRIPT_NAME)
    private fun pidFile(context: Context): File = File(context.filesDir, PID_NAME)

    private fun ensureScript(context: Context): File {
        val file = scriptFile(context)
        if (!file.exists() || file.readText() != SCRIPT_CONTENT) {
            file.writeText(SCRIPT_CONTENT)
            file.setExecutable(true, false)
        }
        return file
    }

    suspend fun getActiveHz(context: Context): Int? = withContext(Dispatchers.IO) {
        if (!Shell.getShell().isRoot) return@withContext null
        val pidPath = pidFile(context).absolutePath
        val res = Shell.cmd(
            "if [ -f '$pidPath' ]; then " +
                "p=$(cat '$pidPath'); " +
                "if kill -0 \"${'$'}p\" 2>/dev/null; then " +
                    "tr '\\0' ' ' < /proc/${'$'}p/cmdline 2>/dev/null; " +
                "fi; " +
            "fi"
        ).exec()
        val out = res.out.joinToString(" ").trim()
        if (!res.isSuccess || out.isBlank()) return@withContext null
        val match = Regex("""maxhz_custom\.sh\s+(\d+)""").find(out)
        match?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    suspend fun start(
        context: Context,
        peakHz: Int,
        idleHz: Int,
        aodHz: Int
    ): Boolean = withContext(Dispatchers.IO) {
        if (!Shell.getShell().isRoot) return@withContext false
        val script = ensureScript(context)
        val scriptPath = script.absolutePath
        val pidPath = pidFile(context).absolutePath
        val res = Shell.cmd(
            "if [ -f '$pidPath' ]; then kill $(cat '$pidPath') 2>/dev/null; fi",
            "pkill -f '[m]axhz_custom.sh' 2>/dev/null",
            "chmod 755 '$scriptPath'",
            "nohup sh '$scriptPath' $peakHz $idleHz $aodHz >/dev/null 2>&1 & echo $! > '$pidPath'"
        ).exec()
        res.isSuccess
    }

    suspend fun stop(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (!Shell.getShell().isRoot) return@withContext false
        val pidPath = pidFile(context).absolutePath
        val res = Shell.cmd(
            "if [ -f '$pidPath' ]; then kill $(cat '$pidPath') 2>/dev/null; rm -f '$pidPath'; fi",
            "pkill -f '[m]axhz_custom.sh' 2>/dev/null",
            "settings delete system min_refresh_rate >/dev/null 2>&1",
            "settings delete system peak_refresh_rate >/dev/null 2>&1"
        ).exec()
        res.isSuccess
    }
}
