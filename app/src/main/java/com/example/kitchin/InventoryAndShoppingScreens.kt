package com.example.kitchin

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    var aiIsliyor by remember { mutableStateOf(false) }
    var sesKaydiAktif by remember { mutableStateOf(false) }
    var sesCozuluyor by remember { mutableStateOf(false) }
    var sesMetni by remember { mutableStateOf("") }
    var sesCanliMetni by remember { mutableStateOf("") }
    var speechRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    val taninanUrunler = remember { mutableStateListOf<InventoryItem>() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun aiUrunleriniYukle(islem: suspend () -> List<InventoryItem>) {
        scope.launch {
            aiIsliyor = true
            try {
                taninanUrunler.clear()
                taninanUrunler.addAll(islem())
                onStatus("${taninanUrunler.size} ürün bulundu. Kaydetmeden önce kontrol et.")
            } catch (e: Exception) {
                onStatus(e.localizedMessage ?: "Ürünler tanınamadı. Tekrar deneyin.")
            } finally {
                aiIsliyor = false
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) aiUrunleriniYukle {
            val bitmap = withContext(Dispatchers.IO) {
                val resolver = context.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw Exception("Fiş görseli açılamadı.")
                var sampleSize = 1
                while (bounds.outWidth / sampleSize > 1800 || bounds.outHeight / sampleSize > 1800) sampleSize *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    ?: throw Exception("Fiş görseli açılamadı.")
            }
            try { repo.urunleriGorseldenTani(bitmap) } finally { bitmap.recycle() }
        }
    }

    fun sesliGirisiBaslat() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onStatus("Bu cihazda konuşma tanıma hizmeti bulunamadı.")
            return
        }
        try {
            sesMetni = ""
            sesCanliMetni = ""
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    sesKaydiAktif = true
                    onStatus("Dinliyorum… Ürünleri tek tek ve miktarlarıyla söyle.")
                }
                override fun onBeginningOfSpeech() { sesKaydiAktif = true }
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() { sesCozuluyor = true }
                override fun onError(error: Int) {
                    sesKaydiAktif = false
                    sesCozuluyor = false
                    sesCanliMetni = ""
                    speechRecognizer?.destroy()
                    speechRecognizer = null
                    val message = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Konuşma net anlaşılamadı. Gürültüsüz bir yerde tekrar deneyin."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Konuşma hizmeti meşgul. Birkaç saniye sonra tekrar deneyin."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Sesle eklemek için mikrofon izni gerekli."
                        else -> "Konuşma tanınamadı. Tekrar deneyin veya metni kendiniz yazın."
                    }
                    onStatus(message)
                }
                override fun onResults(results: Bundle?) {
                    sesKaydiAktif = false
                    sesCozuluyor = false
                    sesCanliMetni = ""
                    sesMetni = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    speechRecognizer?.destroy()
                    speechRecognizer = null
                    onStatus(if (sesMetni.isBlank()) "Konuşma anlaşılamadı. Daha net tekrar deneyin." else "Konuşma yazıya döküldü. Metni kontrol edip ürünleri çıkar.")
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    sesCanliMetni = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Ürünleri ve miktarlarını tek tek söyleyin")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            sesKaydiAktif = true
            sesCozuluyor = false
            recognizer.startListening(intent)
        } catch (e: Exception) {
            speechRecognizer?.destroy()
            speechRecognizer = null
            sesKaydiAktif = false
            sesCozuluyor = false
            onStatus("Konuşma tanıma başlatılamadı: ${e.localizedMessage ?: "cihaz hizmeti kullanılamıyor"}")
        }
    }

    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) sesliGirisiBaslat() else onStatus("Sesle eklemek için mikrofon izni gerekli.")
    }

    DisposableEffect(Unit) {
        onDispose {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
    }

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
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xFFF3F7F3)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(shape = CircleShape, color = Color.White) {
                                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                                    Text("✦", color = KitchInGreen, style = MaterialTheme.typography.titleLarge)
                                }
                            }
                            Column {
                                Text("Hızlı ekle", color = KitchInGreen, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text("Fişini seç veya ürünleri söyle", color = KitchInTextMuted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            enabled = !aiIsliyor && !sesKaydiAktif,
                            shape = RoundedCornerShape(18.dp),
                            color = KitchInGreenSoft,
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                Modifier.fillMaxWidth().heightIn(min = 112.dp).padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(shape = CircleShape, color = Color.White) {
                                    Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) { Text("🧾") }
                                }
                                Text("Fişle ekle", color = KitchInGreen, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("Fiş fotoğrafı seç", color = KitchInTextMuted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Surface(
                            onClick = {
                                if (sesKaydiAktif) {
                                    sesCozuluyor = true
                                    runCatching { speechRecognizer?.stopListening() }
                                        .onFailure { onStatus("Konuşma durdurulamadı. Yeniden deneyin.") }
                                } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                    sesliGirisiBaslat()
                                } else {
                                    microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            enabled = !aiIsliyor && !sesCozuluyor,
                            shape = RoundedCornerShape(18.dp),
                            color = if (sesKaydiAktif) Color(0xFFD8EADF) else Color(0xFFE8F3ED),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                Modifier.fillMaxWidth().heightIn(min = 112.dp).padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(shape = CircleShape, color = Color.White) {
                                    Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) { Text("🎙️") }
                                }
                                Text(
                                    when { sesCozuluyor -> "Anlaşılıyor…"; sesKaydiAktif -> "Bitir"; else -> "Sesle ekle" },
                                    color = KitchInGreen,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(if (sesKaydiAktif) "Ürünleri miktarıyla söyle" else "Konuşarak ürün ekle", color = KitchInTextMuted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    Text(
                        when {
                            aiIsliyor -> "Gemini ürünleri ayırıyor…"
                            sesKaydiAktif && sesCanliMetni.isNotBlank() -> "Duyulan: $sesCanliMetni"
                            sesKaydiAktif -> "Dinliyorum… Sessiz bir yerde ürünleri tek tek söyle."
                            else -> "Örnek: ‘2 litre süt, 1 paket makarna.’ Konuşma metnini ürünlere çevirmek için Firebase AI kullanılır."
                        },
                        color = KitchInTextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (sesMetni.isNotBlank()) {
                        OutlinedTextField(
                            value = sesMetni,
                            onValueChange = { sesMetni = it },
                            label = { Text("Duyulan konuşma — gerekirse düzelt") },
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 4
                        )
                        Button(
                            onClick = { aiUrunleriniYukle { repo.urunleriMetindenTani(sesMetni) } },
                            enabled = !aiIsliyor && sesMetni.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = KitchInGreen, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) { Text("Konuşmadan ürünleri bul", fontWeight = FontWeight.Bold) }
                    }
                    if (taninanUrunler.isNotEmpty()) {
                        HorizontalDivider(color = Color(0xFFE8EEE9))
                        Text("Bulunan ürünleri kontrol et", color = KitchInGreen, fontWeight = FontWeight.SemiBold)
                        taninanUrunler.forEachIndexed { index, product ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = product.urunAdi,
                                        onValueChange = { taninanUrunler[index] = product.copy(urunAdi = it) },
                                        label = { Text("Ürün") },
                                        singleLine = true,
                                        colors = fieldColors,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { taninanUrunler.removeAt(index) }) { Text("Kaldır") }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = product.miktar.toString(),
                                        onValueChange = { text -> text.replace(",", ".").toDoubleOrNull()?.let { taninanUrunler[index] = product.copy(miktar = it) } },
                                        label = { Text("Miktar") },
                                        singleLine = true,
                                        colors = fieldColors,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = product.birim,
                                        onValueChange = { taninanUrunler[index] = product.copy(birim = it) },
                                        label = { Text("Birim") },
                                        singleLine = true,
                                        colors = fieldColors,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        Button(
                            onClick = {
                                repo.topluUrunEkle(evId, taninanUrunler.toList()) { ok, message ->
                                    onStatus(message ?: if (ok) "Ürünler envantere eklendi." else "Ürünler eklenemedi.")
                                    if (ok) taninanUrunler.clear()
                                }
                            },
                            enabled = !aiIsliyor && taninanUrunler.all { it.urunAdi.isNotBlank() && it.miktar > 0.0 },
                            colors = ButtonDefaults.buttonColors(containerColor = KitchInGreen, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) { Text("Kontrol ettim, envantere ekle", fontWeight = FontWeight.Bold) }
                    }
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
