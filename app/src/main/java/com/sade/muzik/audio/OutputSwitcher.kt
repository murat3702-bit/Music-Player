package com.sade.muzik.audio

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import android.widget.Toast

/**
 * "Yayınla / Çıkış seç": sistemin ses çıkışı seçicisini açar. Bluetooth kulaklık/hoparlör, kablolu çıkış,
 * telefon hoparlörü ve sistemin tanıdığı uzak oynatma hedefleri listelenir; seçilen cihaza ses aktarımını
 * sistem yapar (çalan müzik kesilmeden yeni çıkışa geçer).
 */
object OutputSwitcher {

    fun show(ctx: Context) {
        val opened = tryOpen(ctx)
        if (!opened) {
            Toast.makeText(ctx, "Çıkış seçici bu cihazda açılamadı", Toast.LENGTH_SHORT).show()
        }
    }

    private fun start(ctx: Context, intent: Intent): Boolean {
        if (ctx !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    private fun tryOpen(ctx: Context): Boolean {
        // Android 14+: uygulama içinden sistemin çıkış seçici penceresi
        if (Build.VERSION.SDK_INT >= 34) {
            val ok = runCatching { MediaRouter2.getInstance(ctx).showSystemOutputSwitcher() }.getOrDefault(false)
            if (ok) return true
        }
        // Android 11–13: ayarlar uygulamasının medya çıkışı paneli
        if (Build.VERSION.SDK_INT >= 30) {
            val panel = Intent("com.android.settings.panel.action.MEDIA_OUTPUT")
                .putExtra("com.android.settings.panel.extra.PACKAGE_NAME", ctx.packageName)
            if (start(ctx, panel)) return true
        }
        // Android 10+: ses paneli (çıkış seçimini içerir)
        if (Build.VERSION.SDK_INT >= 29) {
            if (start(ctx, Intent(Settings.Panel.ACTION_VOLUME))) return true
        }
        // Eski sürümler: Bluetooth ayarları
        return start(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }
}
