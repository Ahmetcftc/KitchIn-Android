package com.example.kitchin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.kitchin.ui.theme.KitchInTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            text = "Kitch In - Veri Test Paneli",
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
            // 1. GİRİŞ / KAYIT EKRANI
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
            // 2. EV OLUŞTURMA / EVE KATILMA EKRANI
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
            // 3. ORTAK ENVANTER, ALIŞVERİŞ VE FİŞ/SES EKRANI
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

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (seciliSekme == 0) {
                    Button(onClick = { seciliSekme = 0 }, modifier = Modifier.weight(1f)) { Text("Envanter") }
                } else {
                    OutlinedButton(onClick = { seciliSekme = 0 }, modifier = Modifier.weight(1f)) { Text("Envanter") }
                }
                if (seciliSekme == 1) {
                    Button(onClick = { seciliSekme = 1 }, modifier = Modifier.weight(1f)) { Text("Alışveriş") }
                } else {
                    OutlinedButton(onClick = { seciliSekme = 1 }, modifier = Modifier.weight(1f)) { Text("Alışveriş") }
                }
                if (seciliSekme == 2) {
                    Button(onClick = { seciliSekme = 2 }, modifier = Modifier.weight(1f)) { Text("Fiş / Ses") }
                } else {
                    OutlinedButton(onClick = { seciliSekme = 2 }, modifier = Modifier.weight(1f)) { Text("Fiş / Ses") }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (seciliSekme == 2) {
                // BARIŞ'IN FİŞ / SES / ELLE EKLEME EKRANI (gerçek evId ile)
                ReceiptScannerScreen(
                    evId = evId,
                    modifier = Modifier.weight(1f)
                )
            } else {
                var urunAdi by remember { mutableStateOf("") }
                var miktarText by remember { mutableStateOf("1") }
                var birim by remember { mutableStateOf("ADET") }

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

                Spacer(modifier = Modifier.height(8.dp))

                if (seciliSekme == 0) {
                    val envanter by repo.envanteriDinle(evId).collectAsState(initial = emptyList())

                    Button(
                        onClick = {
                            val miktar = miktarText.replace(",", ".").toDoubleOrNull() ?: 1.0
                            repo.urunEkle(
                                evId,
                                InventoryItem(urunAdi = urunAdi, miktar = miktar, birim = birim)
                            ) { ok, msg ->
                                durumMesaji = msg ?: ""
                                if (ok) urunAdi = ""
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
                } else {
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
            }
        }
    }
}
