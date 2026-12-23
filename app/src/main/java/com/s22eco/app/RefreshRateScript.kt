package com.s22eco.app

import android.content.Context
import android.provider.Settings
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object RefreshRateScript {

    /**
     * يقرأ التردد النشط الحالي مباشرةً من إعدادات النظام
     * بدون تشغيل أي سكربت خلفي أو استهلاك للبطارية.
     */
    suspend fun getActiveHz(context: Context): Int? = withContext(Dispatchers.IO) {
        return@withContext try {
            val peak = Settings.System.getFloat(
                context.contentResolver,
                "peak_refresh_rate",
                0f
            )
            if (peak > 0f) peak.toInt() else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * يطبّق التردد بأمان لمرة واحدة فقط:
     * 1. يوقف أي نسخة قديمة من سكربت maxhz_custom.sh إن كانت شغالة.
     * 2. يضبط القيم مباشرةً عبر settings put بدون حلقة while true أو nohup.
     */
    suspend fun start(
        context: Context,
        peakHz: Int,
        idleHz: Int,
        aodHz: Int
    ): Boolean = withContext(Dispatchers.IO) {
        if (!Shell.getShell().isRoot) return@withContext false

        // قيم آمنة لتجنب تعليق Samsung One UI
        val safePeak = peakHz.coerceIn(60, 144)
        val safeMin = idleHz.coerceIn(24, safePeak)

        val pkg = context.packageName
        val res = Shell.cmd(
            "pkill -f '[m]axhz_custom.sh' 2>/dev/null || true",
            "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS 2>/dev/null || true",
            "settings put global restricted_device_performance 0",
            "settings put system min_refresh_rate ${safeMin}.0",
            "settings put system peak_refresh_rate ${safePeak}.0"
        ).exec()

        res.isSuccess
    }

    /**
     * يوقف أي سكربت قديم ويعيد إعدادات التردد لوضع المصنع الافتراضي.
     */
    suspend fun stop(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (!Shell.getShell().isRoot) return@withContext false

        val res = Shell.cmd(
            "pkill -f '[m]axhz_custom.sh' 2>/dev/null || true",
            "settings delete system min_refresh_rate 2>/dev/null || true",
            "settings delete system peak_refresh_rate 2>/dev/null || true"
        ).exec()

        res.isSuccess
    }
}
