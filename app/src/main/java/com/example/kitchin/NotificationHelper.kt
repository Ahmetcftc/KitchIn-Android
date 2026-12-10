package com.example.kitchin

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object NotificationHelper {
    private const val KANAL_ID = "kitchin_uyari_kanali"
    private const val KANAL_ADI = "Kitch In Uyarıları"

    fun kanalOlustur(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val kanal = NotificationChannel(
                KANAL_ID,
                KANAL_ADI,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Kritik stok, son tüketim tarihi ve aile sohbeti bildirimleri"
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(kanal)
        }
    }

    fun bildirimIznimizVarMi(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @Suppress("MissingPermission")
    fun bildirimGoster(
        context: Context,
        baslik: String,
        icerik: String,
        bildirimId: Int = (System.currentTimeMillis() % 100000).toInt()
    ) {
        kanalOlustur(context)
        if (!bildirimIznimizVarMi(context)) return

        val bildirim = NotificationCompat.Builder(context, KANAL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(baslik)
            .setContentText(icerik)
            .setStyle(NotificationCompat.BigTextStyle().bigText(icerik))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(bildirimId, bildirim)
    }
}