package com.example.kitchin

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class KitchInMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        KitchenRepository().fcmTokenKaydet(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val baslik = message.notification?.title
            ?: message.data["title"]
            ?: "Kitch In Bildirimi"
        val icerik = message.notification?.body
            ?: message.data["body"]
            ?: "Mutfağınızda yeni bir güncelleme var."

        NotificationHelper.bildirimGoster(this, baslik, icerik)
    }
}