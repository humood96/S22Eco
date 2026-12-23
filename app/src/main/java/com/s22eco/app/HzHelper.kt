package com.s22eco.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.view.Display
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import kotlin.math.roundToInt

data class DeviceHzCaps(
    val supportedRates: List<Int>,
    val minHz: Int,
    val maxHz: Int,
    val supports10Hz: Boolean,
    val supports96Hz: Boolean,
    val isSamsung: Boolean
)

object HzHelper {
    private const val CHANNEL_ID = "s22eco_hz_overlay"
    private const val NOTIF_ID = 2201

    fun detectCaps(context: Context): DeviceHzCaps {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.display
        } else {
            @Suppress("DEPRECATION")
            wm.defaultDisplay
        }

        val rawRates = display?.supportedModes
            ?.map { it.refreshRate.roundToInt() }
            ?.filter { it > 0 }
            ?.distinct()
            ?.sorted()
            ?: listOf(60)

        val isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        val reportedMax = rawRates.lastOrNull() ?: 60

        // Samsung One UI often reports only [120] in supportedModes.
        // Fall back to practical steps up to the reported max.
        val effectiveRates = if (rawRates.size <= 1 && reportedMax >= 90) {
            buildList {
                add(24)
                add(60)
                if (reportedMax >= 96) add(96)
                add(reportedMax)
            }.distinct().sorted()
        } else {
            rawRates
        }

        val min = effectiveRates.firstOrNull() ?: 60
        val max = effectiveRates.lastOrNull() ?: 60

        return DeviceHzCaps(
            supportedRates = effectiveRates,
            minHz = min,
            maxHz = max,
            supports10Hz = rawRates.any { it <= 12 } || (isSamsung && reportedMax >= 120),
            supports96Hz = effectiveRates.any { it in 94..98 },
            isSamsung = isSamsung
        )
    }

    fun showHzNotification(context: Context, hz: Int, isAr: Boolean) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                if (isAr) "مؤشر تردد الشاشة" else "Refresh Rate Indicator",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(ch)
        }

        val icon = createTextIcon(hz.toString())
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle(if (isAr) "تردد الشاشة: ${hz}Hz" else "Refresh Rate: ${hz}Hz")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        nm.notify(NOTIF_ID, notif)
    }

    fun hideHzNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIF_ID)
    }

    private fun createTextIcon(text: String): IconCompat {
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = if (text.length >= 3) 48f else 60f
        }
        val y = (canvas.height / 2f) - ((paint.descent() + paint.ascent()) / 2f)
        canvas.drawText(text, canvas.width / 2f, y, paint)
        return IconCompat.createWithBitmap(bmp)
    }
}
