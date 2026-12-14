package com.example.kitchin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatScreen(
    evId: String,
    kullaniciId: String,
    kullaniciAd: String,
    repo: KitchenRepository,
    onStatus: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val mesajlar by repo.sohbetiDinle(evId).collectAsState(initial = emptyList())
    var yeniMesajText by remember { mutableStateOf("") }
    var istenenUrunText by remember { mutableStateOf("") }
    var istenenMiktarText by remember { mutableStateOf("") }

    val saatFormati = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    fun miktarVeBirimAyir(girdi: String): Pair<Double, String> {
        val temiz = girdi.trim()
        if (temiz.isEmpty()) return 1.0 to "ADET"

        val eslesme = Regex("""^(\d+(?:[.,]\d+)?)\s*(.*)$""").find(temiz)
        if (eslesme != null) {
            val sayi = eslesme.groupValues[1].replace(",", ".").toDoubleOrNull() ?: 1.0
            val birim = eslesme.groupValues[2].trim()
                .uppercase(Locale.forLanguageTag("tr-TR"))
                .ifEmpty { "ADET" }
            return sayi to birim
        }
        return 1.0 to temiz.uppercase(Locale.forLanguageTag("tr-TR"))
    }

    Column(modifier = modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Aile Sohbeti",
            style = MaterialTheme.typography.headlineSmall,
            color = Color(0xFF214E3B),
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (mesajlar.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text("Henüz mesaj yok. İlk mesajı sen gönder!")
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(mesajlar, key = { it.mesajId }) { mesaj ->
                    val benimMesajim = mesaj.gonderenId == kullaniciId
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = if (benimMesajim) Color(0xFFEAF2EB) else Color.White),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = mesaj.gonderenAd,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color(0xFF214E3B)
                                )
                                if (mesaj.zamanDamgasi > 0L) {
                                    Text(
                                        text = saatFormati.format(Date(mesaj.zamanDamgasi)),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = mesaj.metin,
                                style = MaterialTheme.typography.bodyMedium
                            )

                            // Sadece ürün istenmiş mesajlarda alışveriş butonu göster
                            if (mesaj.istenenUrun.isNotBlank()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "🛒 İstenen: ${mesaj.istenenUrun} (${mesaj.istenenMiktar} ${mesaj.istenenBirim})",
                                    style = MaterialTheme.typography.labelMedium
                                )
                                Spacer(modifier = Modifier.height(4.dp))

                                if (mesaj.alisveriseEklendiMi) {
                                    Text(
                                        text = "✓ Alışveriş listesine eklendi",
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            repo.mesajdanAlisveriseEkle(
                                                evId = evId,
                                                mesaj = mesaj,
                                                urunAdi = mesaj.istenenUrun,
                                                miktar = mesaj.istenenMiktar,
                                                birim = mesaj.istenenBirim
                                            ) { _, msg -> onStatus(msg ?: "") }
                                        }
                                    ) {
                                        Text("+ Alışveriş Listesine Ekle")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // İsteğe bağlı ürün isteme kutucukları
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = istenenUrunText,
                onValueChange = { istenenUrunText = it },
                label = { Text("Ürün (isteğe bağlı)") },
                singleLine = true,
                modifier = Modifier.weight(1.3f)
            )
            OutlinedTextField(
                value = istenenMiktarText,
                onValueChange = { istenenMiktarText = it },
                label = { Text("Miktar (ör. 2 L)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Mesaj yazma alanı
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = yeniMesajText,
                onValueChange = { yeniMesajText = it },
                label = { Text("Mesaj yaz...") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color(0xFF214E3B), focusedLabelColor = Color(0xFF214E3B), cursorColor = Color(0xFF214E3B))
            )
            Button(
                onClick = {
                    val (miktar, birim) = miktarVeBirimAyir(istenenMiktarText)
                    repo.mesajGonder(
                        evId = evId,
                        gonderenAd = kullaniciAd,
                        metin = yeniMesajText,
                        istenenUrun = istenenUrunText,
                        istenenMiktar = miktar,
                        istenenBirim = birim
                    ) { ok, msg ->
                        if (ok) {
                            yeniMesajText = ""
                            istenenUrunText = ""
                            istenenMiktarText = ""
                        } else {
                            onStatus(msg ?: "Mesaj gönderilemedi.")
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF214E3B))
            ) {
                Text("Gönder")
            }
        }
    }
}
