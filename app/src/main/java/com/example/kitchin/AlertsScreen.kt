package com.example.kitchin

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.firebase.messaging.FirebaseMessaging

@Composable
fun AlertsScreen(
    evId: String,
    repo: KitchenRepository,
    onStatus: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val envanter by repo.envanteriDinle(evId).collectAsState(initial = emptyList())
    val uyarilar = remember(envanter) { AlertHelper.uyarilariHesapla(envanter) }

    LaunchedEffect(Unit) {
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            repo.fcmTokenKaydet(token)
        }
    }

    fun ornekBildirimTetikle() {
        val icerik = if (uyarilar.isNotEmpty()) {
            uyarilar.first().mesaj
        } else {
            "Mutfak stoğunuz kontrol edildi, kritik bir uyarı bulunmuyor."
        }
        NotificationHelper.bildirimGoster(
            context = context,
            baslik = "Kitch In Stok & Tarih Uyarısı",
            icerik = icerik
        )
        onStatus("Bildirim gönderildi!")
    }

    val bildirimIzniLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { izinVerildi ->
        if (izinVerildi) {
            ornekBildirimTetikle()
        } else {
            onStatus("Bildirim izni verilmedi.")
        }
    }

    Column(modifier = modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Kritik Stok ve Tarih Uyarıları",
            style = MaterialTheme.typography.headlineSmall,
            color = Color(0xFF214E3B),
            fontWeight = FontWeight.Bold
        )
        Text("Stok seviyelerini ve tarihleri buradan takip et.", color = Color(0xFF65766C))
        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !NotificationHelper.bildirimIznimizVarMi(context)
                ) {
                    bildirimIzniLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    ornekBildirimTetikle()
                }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF214E3B))
        ) {
            Text("Bildirimi Telefona Gönder / Test Et")
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (uyarilar.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text("Şu an kritik stok veya yaklaşan tarih uyarısı yok.")
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(uyarilar) { uyari ->
                    val etiket = when (uyari.tur) {
                        AlertType.BITTI -> "BİTTİ"
                        AlertType.AZ_KALDI -> "AZ KALDI"
                        AlertType.TARIHI_GECTI -> "TARİHİ GEÇTİ"
                        AlertType.TARIHI_YAKLASIYOR -> "TARİHİ YAKLAŞIYOR"
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF5F0)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = etiket,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF9A4A34)
                                )
                                Text(
                                    text = uyari.mesaj,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }

                            if (uyari.tur == AlertType.BITTI || uyari.tur == AlertType.AZ_KALDI) {
                                TextButton(onClick = {
                                    repo.alisverisListesineEkle(
                                        evId = evId,
                                        urunAdi = uyari.urunAdi,
                                        miktar = 1.0,
                                        birim = "ADET"
                                    ) { _, msg -> onStatus(msg ?: "") }
                                }) {
                                    Text("Listeye Ekle")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
