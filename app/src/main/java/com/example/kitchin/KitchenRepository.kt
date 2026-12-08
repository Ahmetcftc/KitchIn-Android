package com.example.kitchin

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.util.Locale
import com.google.firebase.functions.FirebaseFunctions

class KitchenRepository {
    private val db = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()
    private val functions = FirebaseFunctions.getInstance("us-central1")
    private val trLocale = Locale.forLanguageTag("tr-TR")

    // --- YARDIMCI FONKSİYONLAR ---

    private fun davetKoduUret(): String {
        val karakterler = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { karakterler.random() }.joinToString("")
    }

    private fun normalizeAd(ad: String): String = ad.trim().lowercase(trLocale)

    private fun normalizeBirim(birim: String): String =
        birim.trim().uppercase(trLocale).ifEmpty { "ADET" }
        // Tarif onaylandığında Cloud Function üzerinden stok düşer
fun tarifiOnaylaVeStoktanDus(
    confirmationId: String,
    recipeTitle: String,
    recipeIngredients: List<Map<String, Any?>>,
    onResult: (Boolean, String?) -> Unit
) {
    if (
        confirmationId.isBlank() ||
        recipeTitle.isBlank() ||
        recipeIngredients.isEmpty()
    ) {
        onResult(false, "Tarif bilgileri eksik.")
        return
    }
    

    // Yalnızca envanterde gerçekten bulunan malzemeleri gönder
    val stockIngredients = mutableListOf<Map<String, Any>>()

    for (ingredient in recipeIngredients) {

        val fromInventory = ingredient["fromInventory"] as? Boolean

        if (fromInventory == null) {
            onResult(false, "Malzemenin stok bilgisi eksik.")
            return
        }

        // Evde bulunmayan malzemelerden stok düşülmez
        if (!fromInventory) continue

        val inventoryId =
            (ingredient["inventoryId"] as? String)?.trim()

        val quantity =
            (ingredient["quantity"] as? Number)?.toDouble()

        val unit =
            (ingredient["unit"] as? String)?.trim()

        if (
            inventoryId.isNullOrBlank() ||
            quantity == null ||
            !quantity.isFinite() ||
            quantity <= 0 ||
            unit.isNullOrBlank()
        ) {
            onResult(false, "Malzeme bilgileri geçersiz.")
            return
        }

        stockIngredients.add(
            mapOf(
                "inventoryId" to inventoryId,
                "quantity" to quantity,
                "unit" to unit
            )
        )
    }

    if (stockIngredients.isEmpty()) {
        onResult(false, "Stoktan düşülecek malzeme bulunamadı.")
        return
    }

    // Cloud Function'a gönderilecek veriler
    val requestData = hashMapOf<String, Any>(
        "confirmationId" to confirmationId,
        "recipeTitle" to recipeTitle,
        "ingredients" to stockIngredients
    )

    // Firebase Cloud Function çağrısı
    functions
        .getHttpsCallable("confirmRecipeAndDeduct")
        .call(requestData)
        .addOnSuccessListener { result ->

            val response = result.data as? Map<*, *>

            if (response?.get("success") == true) {

                val alreadyProcessed =
                    response["alreadyProcessed"] as? Boolean ?: false

                val message = if (alreadyProcessed) {
                    "Bu tarif daha önce onaylanmış."
                } else {
                    "Tarif onaylandı, stok güncellendi."
                }

                onResult(true, message)

            } else {
                onResult(false, "Sunucudan beklenmeyen yanıt alındı.")
            }
        }
        .addOnFailureListener { error ->
            onResult(
                false,
                error.localizedMessage ?: "Tarif onaylanamadı."
            )
        }
}
 // Gemini üzerinden gerçek ev envanterine göre tarif getirir
            fun tarifleriGetir(
                mode: RecipeMode,
                servings: Int = 2,
                onResult: (Boolean, List<Recipe>, String?) -> Unit
            ) {
                if (servings !in 1..12) {
                    onResult(false, emptyList(), "Kişi sayısı 1-12 arasında olmalı.")
                    return
                }

                val requestData = hashMapOf<String, Any>(
                    "mode" to mode.value,
                    "servings" to servings
                )

                functions
                    .getHttpsCallable("generateRecipes")
                    .call(requestData)
                    .addOnSuccessListener { result ->

                        val response = result.data as? Map<*, *>

                        if (response?.get("success") != true) {
                            onResult(false, emptyList(), "Tarifler alınamadı.")
                            return@addOnSuccessListener
                        }

                        val rawRecipes = response["recipes"] as? List<*>

                        if (rawRecipes.isNullOrEmpty()) {
                            onResult(false, emptyList(), "Tarif bulunamadı.")
                            return@addOnSuccessListener
                        }

                        val recipes = rawRecipes.mapNotNull { rawRecipe ->

                            val recipeData = rawRecipe as? Map<*, *>
                                ?: return@mapNotNull null

                            val title = recipeData["title"] as? String
                                ?: return@mapNotNull null

                            val rawIngredients =
                                recipeData["ingredients"] as? List<*>
                                    ?: return@mapNotNull null

                            val parsedIngredients = rawIngredients.map { rawItem ->

                                val item = rawItem as? Map<*, *>
                                    ?: return@map null

                                val name = item["name"] as? String
                                    ?: return@map null

                                val quantity = (item["quantity"] as? Number)?.toDouble()
                                    ?: return@map null

                                val unit = item["unit"] as? String
                                    ?: return@map null

                                RecipeIngredient(
                                    name = name,
                                    quantity = quantity,
                                    unit = unit,
                                    fromInventory = item["fromInventory"] as? Boolean ?: false,
                                    inventoryId = item["inventoryId"] as? String
                                )
                            }

                            // Bir malzeme bile hatalıysa tarifi kabul etme
                            if (parsedIngredients.any { it == null }) {
                                return@mapNotNull null
                            }

                            val steps = (recipeData["steps"] as? List<*>)
                                ?.mapNotNull { it as? String }
                                ?: return@mapNotNull null

                            if (steps.isEmpty()) {
                                return@mapNotNull null
                            }

                            val missingItems =
                                (recipeData["missingItems"] as? List<*>)
                                    ?.mapNotNull { it as? String }
                                    ?: emptyList()

                            Recipe(
                                title = title,
                                description = recipeData["description"] as? String ?: "",
                                preparationTimeMinutes =
                                    (recipeData["preparationTimeMinutes"] as? Number)?.toInt() ?: 0,
                                servings =
                                    (recipeData["servings"] as? Number)?.toInt() ?: servings,
                                ingredients = parsedIngredients.filterNotNull(),
                                missingItems = missingItems,
                                steps = steps
                            )
                        }

                        if (recipes.isEmpty()) {
                            onResult(false, emptyList(), "Geçerli tarif verisi alınamadı.")
                        } else {
                            onResult(true, recipes, null)
                        }
                    }
                    .addOnFailureListener { error ->
                        onResult(
                            false,
                            emptyList(),
                            error.localizedMessage ?: "Tarifler alınırken hata oluştu."
                        )
                    }
            }
    // --- EV / ORTAK ALAN İŞLEMLERİ ---

    // Yeni ortak mutfak/ev oluşturur ve oluşturan kullanıcıyı bu eve bağlar
    fun evOlustur(aileAdi: String, onResult: (Boolean, String?) -> Unit) {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            onResult(false, "Önce giriş yapmalısınız.")
            return
        }

        val temizAileAdi = aileAdi.trim()
        if (temizAileAdi.isEmpty()) {
            onResult(false, "Lütfen bir ev veya aile adı girin.")
            return
        }

        val evRef = db.collection("Households").document()
        val evId = evRef.id
        val davetKodu = davetKoduUret()

        val yeniEv = Household(
            evId = evId,
            aileAdi = temizAileAdi,
            davetKodu = davetKodu,
            uyeler = listOf(uid)
        )

        val batch = db.batch()
        batch.set(evRef, yeniEv)
        batch.set(
            db.collection("Users").document(uid),
            mapOf("evId" to evId),
            SetOptions.merge()
        )

        batch.commit()
            .addOnSuccessListener { onResult(true, evId) }
            .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
    }

    // Davet koduyla var olan bir eve katılır
    fun davetKoduIleEveKatil(davetKodu: String, onResult: (Boolean, String?) -> Unit) {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            onResult(false, "Önce giriş yapmalısınız.")
            return
        }

        val temizKod = davetKodu.trim().uppercase(Locale.ROOT)
        if (temizKod.isEmpty()) {
            onResult(false, "Davet kodu boş olamaz.")
            return
        }

        db.collection("Households")
            .whereEqualTo("davetKodu", temizKod)
            .limit(1)
            .get()
            .addOnSuccessListener { snapshot ->
                val evDoc = snapshot.documents.firstOrNull()
                if (evDoc == null) {
                    onResult(false, "Bu davet koduna ait bir ev bulunamadı.")
                    return@addOnSuccessListener
                }

                val evId = evDoc.id
                val batch = db.batch()
                batch.update(evDoc.reference, "uyeler", FieldValue.arrayUnion(uid))
                batch.set(
                    db.collection("Users").document(uid),
                    mapOf("evId" to evId),
                    SetOptions.merge()
                )

                batch.commit()
                    .addOnSuccessListener { onResult(true, evId) }
                    .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
            }
            .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
    }

    // Evin bilgilerini (aile adı, davet kodu, üyeler) tek seferlik getirir
    fun evBilgisiniGetir(evId: String, onResult: (Household?) -> Unit) {
        if (evId.isBlank()) {
            onResult(null)
            return
        }
        db.collection("Households").document(evId)
            .get()
            .addOnSuccessListener { doc -> onResult(doc.toObject(Household::class.java)) }
            .addOnFailureListener { onResult(null) }
    }

    // --- ORTAK ENVANTER İŞLEMLERİ ---

    // Evin envanterini canlı dinler (bir üye ekleyince herkesin ekranı anında güncellenir)
    fun envanteriDinle(evId: String): Flow<List<InventoryItem>> = callbackFlow {
        val listener = db.collection("Households").document(evId)
            .collection("Inventory")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    trySend(snapshot.toObjects(InventoryItem::class.java))
                }
            }
        awaitClose { listener.remove() }
    }

    // Tek ürün ekler (varsa miktarını artırır)
    fun urunEkle(evId: String, urun: InventoryItem, onResult: (Boolean, String?) -> Unit) {
        topluUrunEkle(evId, listOf(urun), onResult)
    }

    // Barış'ın fiş/ses modülünden gelen ürün listesini topluca kaydeder.
    // Aynı isim ve birimde ürün zaten varsa miktarını üstüne ekler.
    fun topluUrunEkle(
        evId: String,
        urunler: List<InventoryItem>,
        onResult: (Boolean, String?) -> Unit
    ) {
        if (evId.isBlank()) {
            onResult(false, "Geçerli bir ev seçili değil.")
            return
        }
        if (urunler.isEmpty()) {
            onResult(false, "Eklenecek ürün bulunamadı.")
            return
        }

        val envanterRef = db.collection("Households").document(evId).collection("Inventory")

        envanterRef.get()
            .addOnSuccessListener { snapshot ->
                val mevcutMap = mutableMapOf<Pair<String, String>, InventoryItem>()
                for (mevcut in snapshot.toObjects(InventoryItem::class.java)) {
                    val anahtar = Pair(normalizeAd(mevcut.urunAdi), normalizeBirim(mevcut.birim))
                    mevcutMap[anahtar] = mevcut
                }

                val batch = db.batch()
                var islenenSayisi = 0

                for (gelen in urunler) {
                    val temizAd = gelen.urunAdi.trim()
                    if (temizAd.isEmpty() || gelen.miktar <= 0.0) continue

                    val birim = normalizeBirim(gelen.birim)
                    val anahtar = Pair(normalizeAd(temizAd), birim)
                    val mevcut = mevcutMap[anahtar]

                    if (mevcut != null) {
                        val yeniMiktar = mevcut.miktar + gelen.miktar
                        val guncelUrun = mevcut.copy(
                            miktar = yeniMiktar,
                            sonTuketimTarihi = gelen.sonTuketimTarihi ?: mevcut.sonTuketimTarihi
                        )
                        batch.set(envanterRef.document(mevcut.urunId), guncelUrun)
                        mevcutMap[anahtar] = guncelUrun
                    } else {
                        val yeniId = gelen.urunId.ifBlank { envanterRef.document().id }
                        val yeniUrun = gelen.copy(
                            urunId = yeniId,
                            urunAdi = temizAd,
                            birim = birim
                        )
                        batch.set(envanterRef.document(yeniId), yeniUrun)
                        mevcutMap[anahtar] = yeniUrun
                    }
                    islenenSayisi++
                }

                if (islenenSayisi == 0) {
                    onResult(false, "Geçerli ürün bulunamadı.")
                    return@addOnSuccessListener
                }

                batch.commit()
                    .addOnSuccessListener { onResult(true, "$islenenSayisi ürün envantere eklendi.") }
                    .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
            }
            .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
    }

    // Ürünün miktarını veya bilgilerini günceller (miktar 0 veya altına düşerse siler)
    fun urunGuncelle(evId: String, urun: InventoryItem, onResult: (Boolean, String?) -> Unit) {
        if (urun.urunId.isBlank()) {
            onResult(false, "Ürün ID bulunamadı.")
            return
        }
        if (urun.miktar <= 0.0) {
            urunSil(evId, urun.urunId, onResult)
            return
        }

        db.collection("Households").document(evId)
            .collection("Inventory").document(urun.urunId)
            .set(urun)
            .addOnSuccessListener { onResult(true, "Ürün güncellendi.") }
            .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
    }

    // Ürünü envanterden tamamen siler
    fun urunSil(evId: String, urunId: String, onResult: (Boolean, String?) -> Unit) {
        db.collection("Households").document(evId)
            .collection("Inventory").document(urunId)
            .delete()
            .addOnSuccessListener { onResult(true, "Ürün silindi.") }
            .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
    }

    // Mustafa'nın "Yemeği yaptım" butonu için: kullanılan malzemeleri stoktan düşer
    fun stoktanDus(
        evId: String,
        kullanilanlar: List<Pair<String, Double>>,
        onResult: (Boolean, String?) -> Unit
    ) {
        if (evId.isBlank() || kullanilanlar.isEmpty()) {
            onResult(false, "Düşülecek malzeme bulunamadı.")
            return
        }

        val envanterRef = db.collection("Households").document(evId).collection("Inventory")

        envanterRef.get()
            .addOnSuccessListener { snapshot ->
                val mevcutMap = mutableMapOf<String, InventoryItem>()
                for (mevcut in snapshot.toObjects(InventoryItem::class.java)) {
                    mevcutMap[normalizeAd(mevcut.urunAdi)] = mevcut
                }

                val batch = db.batch()
                for ((ad, dusulecekMiktar) in kullanilanlar) {
                    if (dusulecekMiktar <= 0.0) continue
                    val anahtar = normalizeAd(ad)
                    val mevcut = mevcutMap[anahtar] ?: continue
                    val kalan = mevcut.miktar - dusulecekMiktar

                    if (kalan <= 0.0) {
                        batch.delete(envanterRef.document(mevcut.urunId))
                        mevcutMap.remove(anahtar)
                    } else {
                        val guncel = mevcut.copy(miktar = kalan)
                        batch.update(envanterRef.document(mevcut.urunId), "miktar", kalan)
                        mevcutMap[anahtar] = guncel
                    }
                }

                batch.commit()
                    .addOnSuccessListener { onResult(true, "Stok güncellendi.") }
                    .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
            }
            .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
    }

    // --- ORTAK ALIŞVERİŞ LİSTESİ İŞLEMLERİ ---

    // Ortak alışveriş listesini canlı dinler
    fun alisverisListesiniDinle(evId: String): Flow<List<ShoppingItem>> = callbackFlow {
        val listener = db.collection("Households").document(evId)
            .collection("ShoppingList")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    trySend(snapshot.toObjects(ShoppingItem::class.java))
                }
            }
        awaitClose { listener.remove() }
    }

    // Ortak alışveriş listesine yeni ürün ekler
    fun alisverisListesineEkle(
        evId: String,
        urunAdi: String,
        miktar: Double = 1.0,
        birim: String = "ADET",
        onResult: (Boolean, String?) -> Unit
    ) {
        val temizAd = urunAdi.trim()
        if (evId.isBlank() || temizAd.isEmpty()) {
            onResult(false, "Ev veya ürün adı geçersiz.")
            return
        }

        val listeRef = db.collection("Households").document(evId).collection("ShoppingList").document()
        val yeniKayit = ShoppingItem(
            listeId = listeRef.id,
            urunAdi = temizAd,
            miktar = if (miktar > 0.0) miktar else 1.0,
            birim = normalizeBirim(birim),
            durum = "Alınacak",
            ekleyenUye = auth.currentUser?.uid ?: ""
        )

        listeRef.set(yeniKayit)
            .addOnSuccessListener { onResult(true, "Alışveriş listesine eklendi.") }
            .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
    }

    // Ürünü "Alındı" olarak işaretler ve istenirse otomatik ortak envantere aktarır
    fun alindiIsaretleVeEnvantereAktar(
        evId: String,
        item: ShoppingItem,
        envantereAktar: Boolean = true,
        onResult: (Boolean, String?) -> Unit
    ) {
        if (item.listeId.isBlank()) {
            onResult(false, "Liste öğesi geçersiz.")
            return
        }

        db.collection("Households").document(evId)
            .collection("ShoppingList").document(item.listeId)
            .update("durum", "Alındı")
            .addOnSuccessListener {
                if (envantereAktar) {
                    val yeniEnvanterUrunu = InventoryItem(
                        urunAdi = item.urunAdi,
                        miktar = item.miktar,
                        birim = item.birim
                    )
                    urunEkle(evId, yeniEnvanterUrunu, onResult)
                } else {
                    onResult(true, "Alındı olarak işaretlendi.")
                }
            }
            .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
    }

    // Alışveriş listesinden ürün siler
    fun alisveristenSil(evId: String, listeId: String, onResult: (Boolean, String?) -> Unit) {
        db.collection("Households").document(evId)
            .collection("ShoppingList").document(listeId)
            .delete()
            .addOnSuccessListener { onResult(true, "Listeden silindi.") }
            .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
    }


    // --- AİLE SOHBETİ & BİLDİRİM İŞLEMLERİ ---

    // Evin sohbet mesajlarını canlı olarak dinler (zaman sırasıyla)
    fun sohbetiDinle(evId: String): Flow<List<ChatMessage>> = callbackFlow {
        val listener = db.collection("Households").document(evId)
            .collection("Messages")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    val mesajlar = snapshot.toObjects(ChatMessage::class.java)
                        .sortedBy { it.zamanDamgasi }
                    trySend(mesajlar)
                }
            }
        awaitClose { listener.remove() }
    }

    // Aile sohbetine yeni mesaj gönderir
    // Aile sohbetine yeni mesaj gönderir (isteğe bağlı ürün isteğiyle birlikte)
    fun mesajGonder(
        evId: String,
        gonderenAd: String,
        metin: String,
        istenenUrun: String = "",
        istenenMiktar: Double = 1.0,
        istenenBirim: String = "ADET",
        onResult: (Boolean, String?) -> Unit
    ) {
        val uid = auth.currentUser?.uid
        val temizMetin = metin.trim()
        val temizUrun = istenenUrun.trim()

        if (uid == null || evId.isBlank() || (temizMetin.isEmpty() && temizUrun.isEmpty())) {
            onResult(false, "Mesaj boş olamaz.")
            return
        }

        val birim = normalizeBirim(istenenBirim)
        val miktar = if (istenenMiktar > 0.0) istenenMiktar else 1.0
        val gosterilecekMetin = temizMetin.ifEmpty { "$temizUrun lazım ($miktar $birim)" }

        val mesajRef = db.collection("Households").document(evId)
            .collection("Messages").document()

        val yeniMesaj = ChatMessage(
            mesajId = mesajRef.id,
            gonderenId = uid,
            gonderenAd = gonderenAd.ifBlank { "Aile Üyesi" },
            metin = gosterilecekMetin,
            zamanDamgasi = System.currentTimeMillis(),
            istenenUrun = temizUrun,
            istenenMiktar = miktar,
            istenenBirim = birim,
            alisveriseEklendiMi = false
        )

        mesajRef.set(yeniMesaj)
            .addOnSuccessListener { onResult(true, "Mesaj gönderildi.") }
            .addOnFailureListener { e -> onResult(false, e.localizedMessage) }
    }

    // Sohbet mesajından doğrudan ortak alışveriş listesine ürün ekler ve mesajı işaretler
    fun mesajdanAlisveriseEkle(
        evId: String,
        mesaj: ChatMessage,
        urunAdi: String,
        miktar: Double = 1.0,
        birim: String = "ADET",
        onResult: (Boolean, String?) -> Unit
    ) {
        alisverisListesineEkle(evId, urunAdi, miktar, birim) { ok, msg ->
            if (ok && mesaj.mesajId.isNotBlank()) {
                db.collection("Households").document(evId)
                    .collection("Messages").document(mesaj.mesajId)
                    .update("alisveriseEklendiMi", true)
            }
            onResult(ok, msg)
        }
    }

    // Cihazın FCM bildirim token'ını aktif kullanıcının Firestore kaydına yazar
    fun fcmTokenKaydet(token: String) {
        val uid = auth.currentUser?.uid ?: return
        if (token.isBlank()) return
        db.collection("Users").document(uid)
            .set(mapOf("fcmToken" to token), SetOptions.merge())
    }
}