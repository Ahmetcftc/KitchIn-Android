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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.delay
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
                KitchInTestApp(modifier = Modifier.fillMaxSize())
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
    var seciliSekme by remember { mutableIntStateOf(0) }

    LaunchedEffect(durumMesaji) {
        if (durumMesaji.isNotBlank()) {
            delay(3200)
            durumMesaji = ""
        }
    }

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

    val anaEkranAcik = girisYapildi && !aktifKullanici?.evId.isNullOrBlank()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (anaEkranAcik) MaterialTheme.colorScheme.background else Color(0xFFF7FAF7),
        bottomBar = {
            if (anaEkranAcik) {
                NavigationBar(
                    containerColor = Color.White,
                    tonalElevation = 4.dp
                ) {
                    val navColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF214E3B),
                        selectedTextColor = Color(0xFF214E3B),
                        indicatorColor = Color(0xFFEAF2EB),
                        unselectedIconColor = Color(0xFF75847A),
                        unselectedTextColor = Color(0xFF75847A)
                    )
                    val destinations = listOf(
                        Triple("Envanter", R.drawable.ic_nav_inventory, 0),
                        Triple("Alışveriş", R.drawable.ic_nav_shopping, 1),
                        Triple("Fiş/Ses", R.drawable.ic_nav_scan, 5),
                        Triple("Tarif", R.drawable.ic_nav_recipe, 2),
                        Triple("Sohbet", R.drawable.ic_nav_chat, 3),
                        Triple("Uyarılar", R.drawable.ic_nav_alerts, 4)
                    )
                    destinations.forEach { (label, iconId, index) ->
                        NavigationBarItem(
                            selected = seciliSekme == index,
                            onClick = { seciliSekme = index },
                            icon = {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(iconId),
                                    contentDescription = label
                                )
                            },
                            label = { Text(label, maxLines = 1) },
                            alwaysShowLabel = true,
                            colors = navColors
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(
                    if (!girisYapildi || aktifKullanici?.evId.isNullOrBlank()) Color(0xFFF7FAF7)
                    else MaterialTheme.colorScheme.background
                )
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.ic_kitchin_mark),
                    contentDescription = "KitchIn",
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color(0xFF214E3B), androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                        .padding(5.dp)
                )
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onBackground)) {
                            append("Kitch")
                        }
                        withStyle(SpanStyle(color = Color(0xFFF28A62))) {
                            append("In")
                        }
                    },
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-1).sp
                    )
                )
            }

            if (durumMesaji.isNotBlank()) {
                val isError = listOf("hata", "başarısız", "verilmedi", "izin").any {
                    durumMesaji.contains(it, ignoreCase = true)
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    color = if (isError) Color(0xFFFFF1EC) else Color(0xFFEAF2EB)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(if (isError) "!" else "✓", color = if (isError) Color(0xFF9A4A34) else Color(0xFF214E3B), fontWeight = FontWeight.Bold)
                        Text(durumMesaji, modifier = Modifier.weight(1f), color = if (isError) Color(0xFF783D2D) else Color(0xFF214E3B), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { durumMesaji = "" }) { Text("×", color = Color(0xFF65766C)) }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!girisYapildi) {
                var ad by remember { mutableStateOf("") }
                var email by remember { mutableStateOf("") }
                var sifre by remember { mutableStateOf("") }
                var kayitModu by remember { mutableStateOf(true) }
                var authHatasi by remember { mutableStateOf<String?>(null) }

                val authFieldColors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF214E3B),
                    unfocusedBorderColor = Color(0xFFD8E4DB),
                    focusedLabelColor = Color(0xFF214E3B),
                    cursorColor = Color(0xFF214E3B),
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "KitchIn'e hoş geldin",
                        color = Color(0xFF214E3B),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.6).sp
                        ),
                        maxLines = 2
                    )
                    Text(
                        text = if (kayitModu) {
                            "Ortak mutfağını düzenlemek için hesabını hemen oluştur."
                        } else {
                            "Hesabına giriş yap, ortak mutfağını yönetmeye devam et."
                        },
                        color = Color(0xFF65766C),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    if (kayitModu) {
                        OutlinedTextField(
                            value = ad,
                            onValueChange = {
                                ad = it
                                authHatasi = null
                            },
                            label = { Text("Adın") },
                            singleLine = true,
                            colors = authFieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = email,
                        onValueChange = {
                            email = it
                            authHatasi = null
                        },
                        label = { Text("E-posta") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        colors = authFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = sifre,
                        onValueChange = {
                            sifre = it
                            authHatasi = null
                        },
                        label = { Text("Şifre") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        colors = authFieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            authHatasi = null
                            durumMesaji = ""
                            if (kayitModu) {
                                authManager.kayitOl(ad, email, sifre) { ok, msg ->
                                    if (ok) {
                                        authHatasi = null
                                        durumMesaji = "Kayıt başarılı!"
                                        girisYapildi = true
                                    } else {
                                        authHatasi = msg ?: "Kayıt sırasında bir sorun oluştu. Tekrar deneyebilirsin."
                                    }
                                }
                            } else {
                                authManager.girisYap(email, sifre) { ok, msg ->
                                    if (ok) {
                                        authHatasi = null
                                        durumMesaji = "Giriş başarılı!"
                                        girisYapildi = true
                                    } else {
                                        authHatasi = msg ?: "Giriş sırasında bir sorun oluştu. Tekrar deneyebilirsin."
                                    }
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF214E3B),
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Spacer(modifier = Modifier.width(24.dp))
                            Text(
                                text = if (kayitModu) "Hesap Oluştur" else "Giriş Yap",
                                fontWeight = FontWeight.Bold
                            )
                            Text("→", style = MaterialTheme.typography.titleLarge)
                        }
                    }

                    authHatasi?.let { message ->
                        KitchInErrorCard(
                            title = if (kayitModu) "Kayıt oluşturulamadı" else "Giriş yapılamadı",
                            message = message
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (kayitModu) "Zaten hesabın var mı?" else "KitchIn'e yeni misin?",
                            color = Color(0xFF87958B),
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(
                            onClick = {
                                kayitModu = !kayitModu
                                authHatasi = null
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = if (kayitModu) "Giriş Yap" else "Hesap Oluştur",
                                color = Color(0xFF214E3B),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            } else if (aktifKullanici?.evId.isNullOrBlank()) {
                var aileAdi by remember { mutableStateOf("") }
                var davetKodu by remember { mutableStateOf("") }
                var aileHatasi by remember { mutableStateOf<String?>(null) }
                var davetHatasi by remember { mutableStateOf<String?>(null) }
                var davetHatasiBasligi by remember { mutableStateOf("Kod eşleşmedi") }
                val familyFieldColors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF214E3B),
                    unfocusedBorderColor = Color(0xFFD8E4DB),
                    focusedLabelColor = Color(0xFF214E3B),
                    cursorColor = Color(0xFF214E3B),
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Hoş geldin${aktifKullanici?.ad?.let { ", $it" } ?: ""}",
                                color = Color(0xFF214E3B),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Ortak mutfağını oluşturarak başlayabilirsin.",
                                color = Color(0xFF65766C),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        TextButton(onClick = {
                            authManager.cikisYap()
                            aktifKullanici = null
                            aktifEv = null
                            girisYapildi = false
                            durumMesaji = ""
                        }) {
                            Text("Çıkış Yap", color = Color(0xFF214E3B))
                        }
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                        color = Color.White,
                        shadowElevation = 1.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Yeni bir aile mutfağı oluştur",
                                color = Color(0xFF214E3B),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Aile veya ev adını belirle; ortak mutfağınız hemen hazır olsun.",
                                color = Color(0xFF65766C),
                                style = MaterialTheme.typography.bodySmall
                            )
                            OutlinedTextField(
                                value = aileAdi,
                                onValueChange = {
                                    aileAdi = it
                                    aileHatasi = null
                                },
                                label = { Text("Aile / mutfak adı") },
                                singleLine = true,
                                colors = familyFieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    aileHatasi = null
                                    repo.evOlustur(aileAdi) { ok, msg ->
                                        if (ok) {
                                            durumMesaji = "Ev oluşturuldu!"
                                            bilgileriYenile()
                                        } else {
                                            aileHatasi = msg ?: "Aile mutfağı oluşturulamadı. Tekrar deneyebilirsin."
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF214E3B),
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                            ) {
                                Text("Aile Mutfağı Oluştur", fontWeight = FontWeight.Bold)
                            }
                            aileHatasi?.let { message ->
                                KitchInErrorCard(
                                    title = "Aile mutfağı oluşturulamadı",
                                    message = message
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        androidx.compose.material3.HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = Color(0xFFD8E4DB)
                        )
                        Text("veya", color = Color(0xFF87958B), style = MaterialTheme.typography.bodySmall)
                        androidx.compose.material3.HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = Color(0xFFD8E4DB)
                        )
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                        color = Color(0xFFEAF2EB)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Davet kodun mu var?",
                                color = Color(0xFF214E3B),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Ailenden aldığın 6 haneli kodla mutfağa katıl.",
                                color = Color(0xFF65766C),
                                style = MaterialTheme.typography.bodySmall
                            )
                            OutlinedTextField(
                                value = davetKodu,
                                onValueChange = {
                                    davetKodu = it.uppercase(Locale.ROOT)
                                    davetHatasi = null
                                    davetHatasiBasligi = "Kod eşleşmedi"
                                },
                                label = { Text("6 haneli davet kodu") },
                                singleLine = true,
                                colors = familyFieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedButton(
                                onClick = {
                                    davetHatasi = null
                                    repo.davetKoduIleEveKatil(davetKodu) { ok, msg ->
                                        if (ok) {
                                            davetHatasi = null
                                            durumMesaji = "Eve katıldın!"
                                            bilgileriYenile()
                                        } else {
                                            if (msg.equals("Geçersiz davet kodu.", ignoreCase = true)) {
                                                davetHatasiBasligi = "Kod eşleşmedi"
                                                davetHatasi = "Bu kodla eşleşen bir aile bulamadık. Kodu kontrol edip yeniden deneyebilirsin."
                                            } else {
                                                davetHatasiBasligi = "Aileye katılamadık"
                                                davetHatasi = msg ?: "Katılma işlemi tamamlanamadı. Tekrar deneyebilirsin."
                                            }
                                        }
                                    }
                                },
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF214E3B)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF214E3B)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                            ) {
                                Text("Davet Kodu ile Katıl", fontWeight = FontWeight.Bold)
                            }
                            davetHatasi?.let { message ->
                                KitchInErrorCard(
                                    title = davetHatasiBasligi,
                                    message = message
                                )
                            }
                        }
                    }
                }
            } else {
                val evId = aktifKullanici?.evId.orEmpty()
                var cikisOnayiAcik by remember { mutableStateOf(false) }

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
                        cikisOnayiAcik = true
                    }) {
                        Text("Çıkış Yap", color = Color(0xFF214E3B))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                when (seciliSekme) {
                    0 -> InventoryScreen(evId, repo, { durumMesaji = it }, Modifier.weight(1f))
                    1 -> ShoppingScreen(evId, repo, { durumMesaji = it }, Modifier.weight(1f))
                    2 -> {
                        AiRecipeScreen(
                            repo = repo,
                            onStatus = { durumMesaji = it },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    3 -> {
                        ChatScreen(
                            evId = evId,
                            kullaniciId = aktifKullanici?.userId.orEmpty(),
                            kullaniciAd = aktifKullanici?.ad.orEmpty(),
                            repo = repo,
                            onStatus = { durumMesaji = it },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    4 -> {
                        AlertsScreen(
                            evId = evId,
                            repo = repo,
                            onStatus = { durumMesaji = it },
                            modifier = Modifier.weight(1f)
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

                if (cikisOnayiAcik) {
                    AlertDialog(
                        onDismissRequest = {
                            cikisOnayiAcik = false
                        },
                        title = { Text("Çıkış yapmak istiyor musun?") },
                        text = { Text("Hesabından çıkış yapılacak. Devam etmek için yeniden giriş yapman gerekir.") },
                        confirmButton = {
                            TextButton(onClick = {
                                authManager.cikisYap()
                                aktifKullanici = null
                                aktifEv = null
                                girisYapildi = false
                                durumMesaji = ""
                                seciliSekme = 0
                                cikisOnayiAcik = false
                            }) {
                                Text("Çıkış Yap", color = Color(0xFF65766C))
                            }
                        },
                        dismissButton = {
                            Button(
                                onClick = { cikisOnayiAcik = false },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF214E3B),
                                    contentColor = Color.White
                                )
                            ) {
                                Text("İptal Et", fontWeight = FontWeight.SemiBold)
                            }
                        },
                        containerColor = Color.White,
                        titleContentColor = Color(0xFF214E3B)
                    )
                }
            }
        }
    }
}

@Composable
private fun KitchInErrorCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        color = Color(0xFFFFF3EE)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .background(
                        Color(0xFFF8DED5),
                        androidx.compose.foundation.shape.CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "!",
                    color = Color(0xFF9A4A34),
                    fontWeight = FontWeight.Bold
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    color = Color(0xFF8F432F),
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = message,
                    color = Color(0xFF75564D),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
