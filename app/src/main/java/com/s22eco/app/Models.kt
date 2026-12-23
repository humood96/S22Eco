package com.s22eco.app

import android.content.Context

enum class PowerProfile(
    val id: String,
    val p0Freq: String?,
    val p4Freq: String,
    val p7Freq: String
) {
    ECO("eco", null, "1996800", "2169600"),
    MAX_ECO("max_eco", null, "1651200", "1728000"),
    STOCK("stock", "1785600", "2496000", "2995200");

    fun next(): PowerProfile = when (this) {
        ECO -> MAX_ECO
        MAX_ECO -> STOCK
        STOCK -> ECO
    }
}

fun detectProfile(p7Freq: Long?): PowerProfile? = when (p7Freq) {
    2169600L -> PowerProfile.ECO
    1728000L -> PowerProfile.MAX_ECO
    2995200L -> PowerProfile.STOCK
    else -> null
}

data class ManagedApp(
    val userId: Int,
    val packageName: String,
    val displayName: String,
    val isCustom: Boolean = false
) {
    val key: String get() = "$userId:$packageName"
}

data class AppRuntimeState(
    val bucket: Int? = null,
    val runAnyInBg: String? = null,
    val isAvailable: Boolean = true
) {
    val isRestricted: Boolean
        get() = bucket == 45 || runAnyInBg == "ignore"
}

data class StatusSnapshot(
    val isRoot: Boolean = false,
    val policy0: Long? = null,
    val policy4: Long? = null,
    val policy7: Long? = null,
    val gpuMaxPwrLevel: Int? = null,
    val gpuDevfreqMax: Long? = null,
    val lowPower: Boolean = false,
    val renderer: String? = null,
    val batteryLevel: Int? = null,
    val batteryTempC: Float? = null,
    val batteryCycles: Int? = null,
    val batteryProtection: Int? = null,
    val activeProfile: PowerProfile? = null,
    val deviceProfile: DeviceProfile = DeviceProfile()
)

data class CommandResult(
    val success: Boolean,
    val output: String
)

private val PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")

fun isValidPackageName(pkg: String): Boolean = PACKAGE_REGEX.matches(pkg.trim())

object AppPrefs {
    private const val PREF_NAME = "s22_eco_prefs"
    private const val KEY_LANG = "lang"
    private const val KEY_CUSTOM_APPS = "custom_apps"

    val defaultApps: List<ManagedApp> = listOf(
        ManagedApp(150, "com.instagram.android", "Instagram"),
        ManagedApp(150, "com.android.vending", "Play Store"),
        ManagedApp(150, "org.telegram.messenger", "Telegram"),
        ManagedApp(150, "com.whatsapp", "WhatsApp"),
        ManagedApp(0, "com.android.chrome", "Chrome"),
        ManagedApp(0, "com.sec.android.daemonapp", "Samsung Weather"),
        ManagedApp(0, "com.sec.android.app.shealth", "Samsung Health")
    )

    fun getLanguage(context: Context): String {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANG, "ar") ?: "ar"
    }

    fun setLanguage(context: Context, lang: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_LANG, lang).apply()
    }

    fun getCustomApps(context: Context): List<ManagedApp> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_APPS, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .mapNotNull { line ->
                val parts = line.split('|')
                if (parts.size < 3) return@mapNotNull null
                val uid = parts[0].toIntOrNull() ?: return@mapNotNull null
                val pkg = parts[1].trim()
                if (!isValidPackageName(pkg)) return@mapNotNull null
                val label = parts.subList(2, parts.size).joinToString("|").ifBlank { pkg }
                ManagedApp(uid, pkg, label, isCustom = true)
            }.toList()
    }

    fun saveCustomApps(context: Context, apps: List<ManagedApp>) {
        val encoded = apps.filter { it.isCustom }.joinToString("\n") { app ->
            val safeLabel = app.displayName.replace("\n", " ").replace("|", " ").trim()
            "${app.userId}|${app.packageName}|$safeLabel"
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_CUSTOM_APPS, encoded).apply()
    }

    fun getAllApps(context: Context): List<ManagedApp> = defaultApps + getCustomApps(context)
}
