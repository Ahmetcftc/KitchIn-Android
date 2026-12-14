package com.example.kitchin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale

private val KitchInGreen = Color(0xFF214E3B)
private val KitchInGreenSoft = Color(0xFFEAF2EB)
private val KitchInTextMuted = Color(0xFF65766C)

@Composable
fun InventoryScreen(
    evId: String,
    repo: KitchenRepository,
    onStatus: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val envanter by repo.envanteriDinle(evId).collectAsState(initial = emptyList())
    var urunAdi by remember { mutableStateOf("") }
    var miktarText by remember { mutableStateOf("1") }
    var birim by remember { mutableStateOf("ADET") }
    var sktText by remember { mutableStateOf("") }
    var kritikEsikText by remember { mutableStateOf("") }
    var detaylarAcik by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = KitchInGreen,
        unfocusedBorderColor = Color(0xFFD8E4DB),
        focusedLabelColor = KitchInGreen,
        cursorColor = KitchInGreen,
        focusedContainerColor = Color.White,
        unfocusedContainerColor = Color.White
    )

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Mutfağındaki ürünler",
                    color = KitchInGreen,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Stoklarını tek bakışta gör ve kolayca güncelle.",
                    color = KitchInTextMuted,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = KitchInGreenSoft
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Toplam ürün", color = KitchInTextMuted, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${envanter.size}",
                        color = KitchInGreen,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "Envantere ürün ekle",
                        color = KitchInGreen,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = urunAdi,
                        onValueChange = { urunAdi = it },
                        label = { Text("Ürün adı") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = miktarText,
                            onValueChange = { miktarText = it },
                            label = { Text("Miktar") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = birim,
                            onValueChange = { birim = it },
                            label = { Text("Birim") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    TextButton(
                        onClick = { detaylarAcik = !detaylarAcik },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                    ) {
                        Text(
                            if (detaylarAcik) "Ek bilgileri gizle" else "Son tüketim ve az stok bilgisi ekle",
                            color = KitchInGreen
                        )
                    }
                    if (detaylarAcik) {
                        OutlinedTextField(
                            value = sktText,
                            onValueChange = { sktText = it },
                            label = { Text("Son tüketim tarihi (YYYY-AA-GG)") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = kritikEsikText,
                            onValueChange = { kritikEsikText = it },
                            label = { Text("Az stok uyarı eşiği") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Button(
                        onClick = {
                            val miktar = miktarText.replace(",", ".").toDoubleOrNull() ?: 1.0
                            val esik = kritikEsikText.replace(",", ".").toDoubleOrNull()
                            repo.urunEkle(
                                evId,
                                InventoryItem(
                                    urunAdi = urunAdi,
                                    miktar = miktar,
                                    birim = birim,
                                    sonTuketimTarihi = sktText.trim().ifBlank { null },
                                    kritikEsik = esik
                                )
                            ) { ok, message ->
                                onStatus(message ?: if (ok) "Ürün envantere eklendi." else "Ürün eklenemedi.")
                                if (ok) {
                                    urunAdi = ""
                                    sktText = ""
                                    kritikEsikText = ""
                                    detaylarAcik = false
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = KitchInGreen,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Text("Ürünü Ekle", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            Text(
                "Ürün listesi",
                color = KitchInGreen,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (envanter.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "Henüz ürün yok",
                    message = "İlk ürününü ekleyince mutfak stoğun burada görünecek."
                )
            }
        } else {
            items(envanter, key = { it.urunId }) { item ->
                InventoryProductCard(
                    item = item,
                    onDecrease = {
                        repo.urunGuncelle(evId, item.copy(miktar = item.miktar - 1.0)) { _, message ->
                            onStatus(message ?: "Stok güncellendi.")
                        }
                    },
                    onIncrease = {
                        repo.urunGuncelle(evId, item.copy(miktar = item.miktar + 1.0)) { _, message ->
                            onStatus(message ?: "Stok güncellendi.")
                        }
                    },
                    onDelete = {
                        repo.urunSil(evId, item.urunId) { _, message ->
                            onStatus(message ?: "Ürün silindi.")
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun InventoryProductCard(
    item: InventoryItem,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    onDelete: () -> Unit
) {
    val amount = if (item.miktar % 1.0 == 0.0) item.miktar.toInt().toString() else item.miktar.toString()
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(14.dp), color = KitchInGreenSoft) {
                    Box(
                        modifier = Modifier.size(44.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            item.urunAdi.firstOrNull()?.toString()?.uppercase(Locale.ROOT) ?: "Ü",
                            color = KitchInGreen,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.urunAdi, color = KitchInGreen, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(item.konum, color = KitchInTextMuted, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = onDelete) {
                    Text("Sil", color = Color(0xFF9A4A34))
                }
            }
            HorizontalDivider(color = Color(0xFFE8EEE9))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Stok miktarı", color = KitchInTextMuted, style = MaterialTheme.typography.labelMedium)
                    Text("$amount ${item.birim}", color = KitchInGreen, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = onDecrease,
                        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 4.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = KitchInGreenSoft, contentColor = KitchInGreen)
                    ) { Text("−", style = MaterialTheme.typography.titleMedium) }
                    FilledTonalButton(
                        onClick = onIncrease,
                        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 4.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = KitchInGreenSoft, contentColor = KitchInGreen)
                    ) { Text("+", style = MaterialTheme.typography.titleMedium) }
                }
            }
            if (!item.sonTuketimTarihi.isNullOrBlank()) {
                Text("Son tüketim: ${item.sonTuketimTarihi}", color = KitchInTextMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun ShoppingScreen(
    evId: String,
    repo: KitchenRepository,
    onStatus: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val alisveris by repo.alisverisListesiniDinle(evId).collectAsState(initial = emptyList())
    var urunAdi by remember { mutableStateOf("") }
    var miktarText by remember { mutableStateOf("1") }
    var birim by remember { mutableStateOf("ADET") }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = KitchInGreen,
        unfocusedBorderColor = Color(0xFFD8E4DB),
        focusedLabelColor = KitchInGreen,
        cursorColor = KitchInGreen,
        focusedContainerColor = Color.White,
        unfocusedContainerColor = Color.White
    )
    val kalan = alisveris.count { it.durum != "Alındı" }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Alışveriş listesi", color = KitchInGreen, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Evin ihtiyaçlarını birlikte takip edin.", color = KitchInTextMuted, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(10.dp))
            Surface(shape = RoundedCornerShape(16.dp), color = KitchInGreenSoft) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Alınacak ürün", color = KitchInTextMuted, style = MaterialTheme.typography.bodyMedium)
                    Text("$kalan", color = KitchInGreen, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Listeye ekle", color = KitchInGreen, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = urunAdi,
                        onValueChange = { urunAdi = it },
                        label = { Text("Ne almalıyız?") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = miktarText,
                            onValueChange = { miktarText = it },
                            label = { Text("Miktar") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = birim,
                            onValueChange = { birim = it },
                            label = { Text("Birim") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        onClick = {
                            val miktar = miktarText.replace(",", ".").toDoubleOrNull() ?: 1.0
                            repo.alisverisListesineEkle(evId, urunAdi, miktar, birim) { ok, message ->
                                onStatus(message ?: if (ok) "Alışveriş listesine eklendi." else "Ürün eklenemedi.")
                                if (ok) urunAdi = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = KitchInGreen, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        Text("Listeye Ekle", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            Text("Listen", color = KitchInGreen, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        if (alisveris.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "Listen şimdilik boş",
                    message = "İhtiyaç duyduğun ürünleri ekleyince burada göreceksin."
                )
            }
        } else {
            items(alisveris, key = { it.listeId }) { item ->
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = CircleShape, color = if (item.durum == "Alındı") KitchInGreenSoft else Color(0xFFF2F5F2)) {
                                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                    Text(if (item.durum == "Alındı") "✓" else "•", color = KitchInGreen, fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.urunAdi, color = KitchInGreen, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("${item.miktar} ${item.birim}", color = KitchInTextMuted, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                item.durum,
                                color = if (item.durum == "Alındı") KitchInGreen else KitchInTextMuted,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        if (item.durum != "Alındı") {
                            Button(
                                onClick = {
                                    repo.alindiIsaretleVeEnvantereAktar(evId, item) { _, message ->
                                        onStatus(message ?: "Ürün envantere eklendi.")
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = KitchInGreen, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Aldım · Envantere ekle", fontWeight = FontWeight.SemiBold)
                            }
                        }
                        TextButton(
                            onClick = {
                                repo.alisveristenSil(evId, item.listeId) { _, message -> onStatus(message ?: "Listeden kaldırıldı.") }
                            },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                        ) {
                            Text("Listeden kaldır", color = Color(0xFF9A4A34))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStateCard(title: String, message: String) {
    Surface(shape = RoundedCornerShape(20.dp), color = Color.White) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(shape = CircleShape, color = KitchInGreenSoft) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    Text("K", color = KitchInGreen, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
            }
            Text(title, color = KitchInGreen, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(message, color = KitchInTextMuted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
