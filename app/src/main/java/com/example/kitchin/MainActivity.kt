package com.example.kitchin

import android.content.pm.ApplicationInfo
import com.google.firebase.Firebase
import com.google.firebase.initialize
import com.google.firebase.appcheck.appCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.kitchin.ui.theme.KitchInTheme
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.messaging.FirebaseMessaging

// Bilgisayarında yerel Firebase Emulator çalıştırıyorsan burayı true yap
private const val USE_FIREBASE_EMULATOR = false

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
// Firebase App Check - yalnızca Debug
        val isDebug =
            (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

        if (isDebug) {
            Firebase.initialize(context = this)

            Firebase.appCheck.installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )

            // Firebase Emulator bağlantıları - yalnızca istenirse
            if (USE_FIREBASE_EMULATOR) {
                FirebaseAuth.getInstance().useEmulator("10.0.2.2", 9099)
                FirebaseFirestore.getInstance().useEmulator("10.0.2.2", 8080)
                FirebaseFunctions.getInstance("us-central1")
                    .useEmulator("10.0.2.2", 5001)
            }
        }

        enableEdgeToEdge()
        setContent {
            KitchInTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    KitchInTestApp(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

@Composable
fun KitchInTestApp(modifier: Modifier = Modifier) {
    val authManager = remember { AuthManager() }
    val repo = remember { KitchenRepository() }

    var girisYapildi by remember { mutableStateOf(authManager.girisYapilmisMi()) }
    var aktifKullanici by remember { mutableStateOf<User?>(null) }
    var aktifEv by remember { mutableStateOf<Household?>(null) }
    var durumMesaji by remember { mutableStateOf("") }

    fun bilgileriYenile() {
        if (!girisYapildi) return
        authManager.kullaniciBilgisiniGetir { user ->
            aktifKullanici = user
            val evId = user?.evId.orEmpty()
            if (evId.isNotBlank()) {
                repo.evBilgisiniGetir(evId) { ev -> aktifEv = ev }
            } else {
                aktifEv = null
            }
        }
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            repo.fcmTokenKaydet(token)
        }
    }

    LaunchedEffect(girisYapildi) {
        bilgileriYenile()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            text = "Kitch In - Test Paneli",
            style = MaterialTheme.typography.titleLarge
        )

        if (durumMesaji.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = durumMesaji,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (!girisYapildi) {
            var ad by remember { mutableStateOf("") }
            var email by remember { mutableStateOf("") }
            var sifre by remember { mutableStateOf("") }

            OutlinedTextField(
                value = ad,
                onValueChange = { ad = it },
                label = { Text("Adın (Sadece kayıt olurken)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("E-posta") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = sifre,
                onValueChange = { sifre = it },
                label = { Text("Şifre (en az 6 karakter)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        authManager.girisYap(email, sifre) { ok, msg ->
                            if (ok) {
                                durumMesaji = "Giriş başarılı!"
                                girisYapildi = true
                            } else {
                                durumMesaji = "Hata: $msg"
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Giriş Yap")
                }

                OutlinedButton(
                    onClick = {
                        authManager.kayitOl(ad, email, sifre) { ok, msg ->
                            if (ok) {
                                durumMesaji = "Kayıt başarılı!"
                                girisYapildi = true
                            } else {
                                durumMesaji = "Hata: $msg"
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Kayıt Ol")
                }
            }
        } else if (aktifKullanici?.evId.isNullOrBlank()) {
            var aileAdi by remember { mutableStateOf("") }
            var davetKodu by remember { mutableStateOf("") }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Hoş geldin ${aktifKullanici?.ad ?: ""}")
                TextButton(onClick = {
                    authManager.cikisYap()
                    aktifKullanici = null
                    aktifEv = null
                    girisYapildi = false
                    durumMesaji = "Çıkış yapıldı."
                }) {
                    Text("Çıkış Yap")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Yeni Ortak Ev Oluştur", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = aileAdi,
                onValueChange = { aileAdi = it },
                label = { Text("Ev / Aile Adı (Örn: Çiftçi Ailesi)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = {
                    repo.evOlustur(aileAdi) { ok, msg ->
                        durumMesaji = if (ok) "Ev oluşturuldu!" else "Hata: $msg"
                        if (ok) bilgileriYenile()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Ev Oluştur")
            }

            Spacer(modifier = Modifier.height(20.dp))
            Text("Veya Davet Koduyla Katıl", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = davetKodu,
                onValueChange = { davetKodu = it },
                label = { Text("6 Haneli Davet Kodu") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    repo.davetKoduIleEveKatil(davetKodu) { ok, msg ->
                        durumMesaji = if (ok) "Eve katıldın!" else "Hata: $msg"
                        if (ok) bilgileriYenile()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Eve Katıl")
            }
        } else {
            val evId = aktifKullanici?.evId.orEmpty()
            var seciliSekme by remember { mutableIntStateOf(0) }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = aktifEv?.aileAdi ?: "Mutfağım",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Davet Kodu: ${aktifEv?.davetKodu ?: "..."}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                TextButton(onClick = {
                    authManager.cikisYap()
                    aktifKullanici = null
                    aktifEv = null
                    girisYapildi = false
                }) {
                    Text("Çıkış")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = seciliSekme == 0,
                    onClick = { seciliSekme = 0 },
                    label = { Text("Envanter") }
                )
                FilterChip(
                    selected = seciliSekme == 1,
                    onClick = { seciliSekme = 1 },
                    label = { Text("Alışveriş") }
                )
                FilterChip(
                    selected = seciliSekme == 5,
                    onClick = { seciliSekme = 5 },
                    label = { Text("Fiş / Ses") }
                )
                FilterChip(
                    selected = seciliSekme == 2,
                    onClick = { seciliSekme = 2 },
                    label = { Text("AI Tarif") }
                )
                FilterChip(
                    selected = seciliSekme == 3,
                    onClick = { seciliSekme = 3 },
                    label = { Text("Sohbet") }
                )
                FilterChip(
                    selected = seciliSekme == 4,
                    onClick = { seciliSekme = 4 },
                    label = { Text("Uyarılar") }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            var urunAdi by remember { mutableStateOf("") }
            var miktarText by remember { mutableStateOf("1") }
            var birim by remember { mutableStateOf("ADET") }
            var sktText by remember { mutableStateOf("") }
            var kritikEsikText by remember { mutableStateOf("") }

            if (seciliSekme == 0 || seciliSekme == 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = urunAdi,
                        onValueChange = { urunAdi = it },
                        label = { Text("Ürün") },
                        singleLine = true,
                        modifier = Modifier.weight(2f)
                    )
                    OutlinedTextField(
                        value = miktarText,
                        onValueChange = { miktarText = it },
                        label = { Text("Miktar") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = birim,
                        onValueChange = { birim = it },
                        label = { Text("Birim") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
            }

            when (seciliSekme) {
                0 -> {
                    val envanter by repo.envanteriDinle(evId).collectAsState(initial = emptyList())

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = sktText,
                            onValueChange = { sktText = it },
                            label = { Text("SKT (YYYY-AA-GG)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = kritikEsikText,
                            onValueChange = { kritikEsikText = it },
                            label = { Text("Kritik Eşik") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Button(
                        onClick = {
                            val miktar = miktarText.replace(",", ".").toDoubleOrNull() ?: 1.0
                            val esik = kritikEsikText.replace(",", ".").toDoubleOrNull()
                            val temizSkt = sktText.trim().ifBlank { null }
                            repo.urunEkle(
                                evId,
                                InventoryItem(
                                    urunAdi = urunAdi,
                                    miktar = miktar,
                                    birim = birim,
                                    sonTuketimTarihi = temizSkt,
                                    kritikEsik = esik
                                )
                            ) { ok, msg ->
                                durumMesaji = msg ?: ""
                                if (ok) {
                                    urunAdi = ""
                                    sktText = ""
                                    kritikEsikText = ""
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Envantere Ekle")
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(envanter, key = { it.urunId }) { item ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.urunAdi, style = MaterialTheme.typography.titleSmall)
                                        Text("${item.miktar} ${item.birim} • ${item.konum}")
                                        if (!item.sonTuketimTarihi.isNullOrBlank()) {
                                            Text(
                                                "SKT: ${item.sonTuketimTarihi}",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = {
                                            repo.urunGuncelle(
                                                evId,
                                                item.copy(miktar = item.miktar - 1.0)
                                            ) { _, msg -> durumMesaji = msg ?: "" }
                                        }) { Text("-") }
                                        TextButton(onClick = {
                                            repo.urunGuncelle(
                                                evId,
                                                item.copy(miktar = item.miktar + 1.0)
                                            ) { _, msg -> durumMesaji = msg ?: "" }
                                        }) { Text("+") }
                                        TextButton(onClick = {
                                            repo.urunSil(evId, item.urunId) { _, msg ->
                                                durumMesaji = msg ?: ""
                                            }
                                        }) { Text("Sil") }
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    val alisveris by repo.alisverisListesiniDinle(evId).collectAsState(initial = emptyList())

                    Button(
                        onClick = {
                            val miktar = miktarText.replace(",", ".").toDoubleOrNull() ?: 1.0
                            repo.alisverisListesineEkle(evId, urunAdi, miktar, birim) { ok, msg ->
                                durumMesaji = msg ?: ""
                                if (ok) urunAdi = ""
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Alışveriş Listesine Ekle")
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(alisveris, key = { it.listeId }) { item ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.urunAdi, style = MaterialTheme.typography.titleSmall)
                                        Text("${item.miktar} ${item.birim} • ${item.durum}")
                                    }
                                    Row {
                                        if (item.durum != "Alındı") {
                                            TextButton(onClick = {
                                                repo.alindiIsaretleVeEnvantereAktar(evId, item) { _, msg ->
                                                    durumMesaji = msg ?: ""
                                                }
                                            }) { Text("Alındı") }
                                        }
                                        TextButton(onClick = {
                                            repo.alisveristenSil(evId, item.listeId) { _, msg ->
                                                durumMesaji = msg ?: ""
                                            }
                                        }) { Text("Sil") }
                                    }
                                }
                            }
                        }
                    }
                }
                2 -> {
                    AiRecipeScreen(
                        repo = repo,
                        onStatus = { durumMesaji = it }
                    )
                }
                3 -> {
                    ChatScreen(
                        evId = evId,
                        kullaniciId = aktifKullanici?.userId.orEmpty(),
                        kullaniciAd = aktifKullanici?.ad.orEmpty(),
                        repo = repo,
                        onStatus = { durumMesaji = it }
                    )
                }
                4 -> {
                    AlertsScreen(
                        evId = evId,
                        repo = repo,
                        onStatus = { durumMesaji = it }
                    )
                }
                5 -> {
                    // Barış'ın fiş / ses / elle ekleme ekranı (gerçek evId ile)
                    ReceiptScannerScreen(
                        evId = evId,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
