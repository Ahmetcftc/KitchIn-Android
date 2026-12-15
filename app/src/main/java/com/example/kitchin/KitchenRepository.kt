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
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import org.json.JSONObject

import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone
import java.util.UUID
import com.google.android.gms.tasks.Tasks
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.content
import android.graphics.Bitmap

class KitchenRepository {
    private val db = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()
    private val functions = FirebaseFunctions.getInstance("us-central1")
    private val trLocale = Locale.forLanguageTag("tr-TR")

    /** Fiş görselini Firebase AI Logic / Gemini ile ürün listesine çevirir. */
    suspend fun urunleriGorseldenTani(bitmap: Bitmap): List<InventoryItem> {
        val prompt = content {
            image(bitmap)
            text(urunTanimlamaTalimat)
        }
        return urunYanitiOku(aiModel().generateContent(prompt).text)
    }

    suspend fun urunleriMetindenTani(text: String): List<InventoryItem> {
        require(text.isNotBlank()) { "Önce konuşma metnini kontrol edin." }
        val prompt = """
            Kullanıcının Türkçe söylediği alışveriş listesi:
            $text

            Her ayrı ürünü JSON ürün listesine çevir. Ürünleri birleştirme.
            Konuşmada geçen miktar ve birimi aynen kullan; miktar söylenmediyse 1 ADET kabul et.
            Fiyatları, toplamları ve ürün olmayan kelimeleri atla. Yeni ürün uydurma.
            $urunTanimlamaTalimat
        """.trimIndent()
        return urunYanitiOku(aiModel(jsonOutput = true).generateContent(prompt).text)
    }

    private fun aiModel(jsonOutput: Boolean = false) = Firebase.ai(
        backend = GenerativeBackend.googleAI()
    ).generativeModel(
        modelName = "gemini-3.5-flash-lite",
        generationConfig = if (jsonOutput) generationConfig { responseMimeType = "application/json" } else null
    )

    private fun urunYanitiOku(responseText: String?): List<InventoryItem> {
        val rawResponse = responseText?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw Exception("Gemini boş cevap döndürdü.")

        // Gemini cevabının içindeki JSON nesnesini bul.
        val jsonStart = rawResponse.indexOf('{')
        val jsonEnd = rawResponse.lastIndexOf('}')

        if (jsonStart == -1 || jsonEnd < jsonStart) {
            throw Exception("Gemini geçerli bir JSON cevabı döndürmedi.")
        }

        // Markdown işaretlerini ve JSON dışındaki metinleri ayıkla.
        val jsonText = rawResponse.substring(jsonStart, jsonEnd + 1)

        val json = JSONObject(jsonText)

        val products = json.optJSONArray("products")
            ?: throw Exception("Ürün listesi okunamadı. Fişi veya ses kaydını tekrar deneyin.")

        return (0 until products.length()).mapNotNull { index ->
            val item = products.optJSONObject(index) ?: return@mapNotNull null

            val name = item.optString("name").trim()
            val quantity = item.optDouble("quantity", 1.0)

            if (name.isBlank() || !quantity.isFinite() || quantity <= 0.0) {
                return@mapNotNull null
            }

            InventoryItem(
                urunAdi = name,
                miktar = quantity,
                birim = item.optString("unit", "ADET").trim().ifBlank { "ADET" }
            )
        }.also {
            if (it.isEmpty()) {
                throw Exception("Ürün tanınamadı. Daha net bir fiş veya kayıt deneyin.")
            }
        }
    }

    private val urunTanimlamaTalimat = """
        Görseldeki veya metindeki alışveriş ürünlerini çıkar. Fiyatları ürün sanma.
        Yalnızca ürün adı, miktar ve birim döndür. Emin olmadığın ürünü ekleme.
        Türkçe cevap ver ve yalnızca şu JSON biçimini kullan:
        {"products":[{"name":"Domates","quantity":2,"unit":"ADET"}]}
        Miktar/birim belirtilmemişse quantity 1 ve unit "ADET" kullan.
    """.trimIndent()

    // --- YARDIMCI FONKSİYONLAR ---

    private fun davetKoduUret(): String {
        val karakterler = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { karakterler.random() }.joinToString("")
    }

    private fun normalizeAd(ad: String): String = ad.trim().lowercase(trLocale)

    private fun normalizeBirim(birim: String): String =
        birim.trim().uppercase(trLocale).ifEmpty { "ADET" }
        // Tarif onaylandığında Cloud Function üzerinden stok düşer

    // Tarif onaylandığında kullanılan malzemeleri Firestore üzerinden stoktan düşer
    fun tarifiOnaylaVeStoktanDus(
        confirmationId: String,
        recipeIngredients: List<RecipeIngredient>,
        onResult: (Boolean, String?) -> Unit
    ) {
        if (confirmationId.isBlank()) {
            onResult(false, "Tarif kimliği eksik.")
            return
        }

        // Yalnızca gerçekten envanterde bulunan malzemeleri al
        val stockIngredients = recipeIngredients.filter { it.fromInventory }

        if (stockIngredients.isEmpty()) {
            onResult(false, "Stoktan düşülecek malzeme bulunamadı.")
            return
        }

        if (stockIngredients.any {
                it.inventoryId.isNullOrBlank() ||
                        it.quantity <= 0.0 ||
                        !it.quantity.isFinite() ||
                        it.unit.isBlank()
            }
        ) {
            onResult(false, "Tarif malzemelerinden biri hatalı.")
            return
        }

        val uid = auth.currentUser?.uid

        if (uid == null) {
            onResult(false, "Önce giriş yapmalısınız.")
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val alreadyProcessed = Tasks.await(
                    db.runTransaction { transaction ->

                        // 1. Kullanıcının ev bilgisini al
                        val userRef = db.collection("Users").document(uid)
                        val userSnapshot = transaction.get(userRef)

                        if (!userSnapshot.exists()) {
                            throw IllegalStateException("Kullanıcı kaydı bulunamadı.")
                        }

                        val evId = userSnapshot.getString("evId")

                        if (evId.isNullOrBlank()) {
                            throw IllegalStateException("Bir eve bağlı değilsiniz.")
                        }

                        // 2. Ev üyeliğini kontrol et
                        val householdRef = db.collection("Households").document(evId)
                        val householdSnapshot = transaction.get(householdRef)

                        if (!householdSnapshot.exists()) {
                            throw IllegalStateException("Ev kaydı bulunamadı.")
                        }

                        val uyeler = householdSnapshot.get("uyeler") as? List<*>

                        if (uyeler == null || !uyeler.contains(uid)) {
                            throw IllegalStateException("Bu evin üyesi değilsiniz.")
                        }

                        // 3. Aynı tarif daha önce onaylanmış mı?
                        val confirmationRef = householdRef
                            .collection("RecipeConsumptions")
                            .document(confirmationId)

                        val previousConfirmation = transaction.get(confirmationRef)

                        if (previousConfirmation.exists()) {
                            return@runTransaction true
                        }

                        // 4. Kullanılacak ürünlerin kimliklerini al
                        val inventoryRef = householdRef.collection("Inventory")

                        val inventoryIds = stockIngredients
                            .mapNotNull { it.inventoryId?.trim() }
                            .distinct()

                        // Transaction içerisindeki bütün okumaları önce yap
                        val inventorySnapshots = mutableMapOf<String, com.google.firebase.firestore.DocumentSnapshot>()

                        for (id in inventoryIds) {
                            inventorySnapshots[id] =
                                transaction.get(inventoryRef.document(id))
                        }

                        // 5. Birimleri dönüştürmek için yardımcı fonksiyonlar
                        fun normalizeUnit(value: String): String {
                            return Normalizer.normalize(
                                value.trim().lowercase(trLocale),
                                Normalizer.Form.NFD
                            )
                                .replace("\\p{Mn}+".toRegex(), "")
                                .replace("ı", "i")
                                .replace("\\s+".toRegex(), " ")
                        }

                        fun toBaseAmount(
                            quantity: Double,
                            unit: String
                        ): Pair<String, Double>? {

                            val definitions = mapOf(
                                "litre" to Pair("volume", 1000.0),
                                "l" to Pair("volume", 1000.0),
                                "lt" to Pair("volume", 1000.0),
                                "ml" to Pair("volume", 1.0),
                                "mililitre" to Pair("volume", 1.0),
                                "su bardagi" to Pair("volume", 200.0),
                                "cay bardagi" to Pair("volume", 100.0),
                                "yemek kasigi" to Pair("volume", 15.0),
                                "tatli kasigi" to Pair("volume", 10.0),
                                "cay kasigi" to Pair("volume", 5.0),

                                "kg" to Pair("mass", 1000.0),
                                "kilogram" to Pair("mass", 1000.0),
                                "g" to Pair("mass", 1.0),
                                "gr" to Pair("mass", 1.0),
                                "gram" to Pair("mass", 1.0),

                                "adet" to Pair("count", 1.0),
                                "tane" to Pair("count", 1.0)
                            )

                            val definition = definitions[normalizeUnit(unit)]
                                ?: return null

                            return Pair(
                                definition.first,
                                quantity * definition.second
                            )
                        }

                        fun convertToStockUnit(
                            quantity: Double,
                            recipeUnit: String,
                            stockUnit: String
                        ): Double? {

                            val requested = toBaseAmount(quantity, recipeUnit)
                            val stock = toBaseAmount(1.0, stockUnit)

                            if (requested != null && stock != null) {
                                if (requested.first != stock.first) {
                                    return null
                                }

                                return requested.second / stock.second
                            }

                            if (normalizeUnit(recipeUnit) == normalizeUnit(stockUnit)) {
                                return quantity
                            }

                            return null
                        }

                        // 6. Aynı ürün için miktarları birleştir
                        val quantitiesToDeduct = mutableMapOf<String, Double>()

                        for (ingredient in stockIngredients) {
                            val id = ingredient.inventoryId!!.trim()
                            val snapshot = inventorySnapshots[id]
                                ?: throw IllegalStateException("Envanter ürünü okunamadı.")

                            if (!snapshot.exists()) {
                                throw IllegalStateException("${ingredient.name} envanterde bulunamadı.")
                            }

                            val data = snapshot.data
                                ?: throw IllegalStateException("Ürün bilgileri okunamadı.")

                            val stockQuantity = (data["miktar"] as? Number)?.toDouble()
                                ?: throw IllegalStateException("${ingredient.name} stok miktarı hatalı.")

                            val stockUnit = data["birim"] as? String ?: "ADET"

                            if (!stockQuantity.isFinite() || stockQuantity < 0.0) {
                                throw IllegalStateException("${ingredient.name} stok miktarı geçersiz.")
                            }

                            val amount = convertToStockUnit(
                                ingredient.quantity,
                                ingredient.unit,
                                stockUnit
                            ) ?: throw IllegalStateException(
                                "${ingredient.name} için birim dönüşümü yapılamadı."
                            )

                            quantitiesToDeduct[id] =
                                (quantitiesToDeduct[id] ?: 0.0) + amount
                        }

                        // 7. Bütün stokları kontrol et
                        val remainingAmounts = mutableMapOf<String, Double>()

                        for ((id, amount) in quantitiesToDeduct) {
                            val snapshot = inventorySnapshots[id]!!
                            val currentQuantity =
                                (snapshot.get("miktar") as? Number)?.toDouble()
                                    ?: throw IllegalStateException("Stok miktarı okunamadı.")

                            if (currentQuantity + 0.000001 < amount) {
                                val name = snapshot.getString("urunAdi") ?: id
                                throw IllegalStateException("$name için stok yetersiz.")
                            }

                            remainingAmounts[id] = currentQuantity - amount
                        }

                        // 8. Stokları güncelle
                        val deductedItems = mutableListOf<Map<String, Any>>()

                        for ((id, amount) in quantitiesToDeduct) {
                            val snapshot = inventorySnapshots[id]!!
                            val remaining = remainingAmounts[id]!!
                            val productRef = inventoryRef.document(id)

                            if (remaining <= 0.000001) {
                                transaction.delete(productRef)
                            } else {
                                transaction.update(productRef, "miktar", remaining)
                            }

                            deductedItems.add(
                                mapOf(
                                    "inventoryId" to id,
                                    "urunAdi" to (snapshot.getString("urunAdi") ?: id),
                                    "dusulenMiktar" to amount,
                                    "kalanMiktar" to maxOf(remaining, 0.0),
                                    "birim" to (snapshot.getString("birim") ?: "ADET")
                                )
                            )
                        }

                        // 9. Aynı tarifin tekrar stok düşmesini önlemek için kayıt oluştur
                        transaction.set(
                            confirmationRef,
                            mapOf(
                                "uid" to uid,
                                "deducted" to deductedItems,
                                "processedAt" to FieldValue.serverTimestamp()
                            )
                        )

                        false
                    }
                )

                withContext(Dispatchers.Main) {
                    if (alreadyProcessed) {
                        onResult(true, "Bu tarif daha önce onaylanmış.")
                    } else {
                        onResult(true, "Tarif onaylandı, stoklar güncellendi.")
                    }
                }

            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(
                        false,
                        error.localizedMessage ?: "Stok güncellenemedi."
                    )
                }
            }
        }
    }

 // Firebase AI Logic üzerinden gerçek ev envanterine göre tarif getirir
 fun tarifleriGetir(
     mode: RecipeMode,
     servings: Int = 2,
     onResult: (Boolean, List<Recipe>, String?) -> Unit
 ) {
     if (servings !in 1..12) {
         onResult(false, emptyList(), "Kişi sayısı 1-12 arasında olmalı.")
         return
     }

     val uid = auth.currentUser?.uid

     if (uid == null) {
         onResult(false, emptyList(), "Önce giriş yapmalısınız.")
         return
     }

     CoroutineScope(Dispatchers.IO).launch {
         try {
             // 1. Kullanıcının evini bul
             val userSnapshot = Tasks.await(
                 db.collection("Users")
                     .document(uid)
                     .get()
             )

             val evId = userSnapshot.getString("evId")

             if (evId.isNullOrBlank()) {
                 throw Exception("Kullanıcının bir eve bağlantısı yok.")
             }

             // 2. Ev üyeliğini kontrol et
             val householdSnapshot = Tasks.await(
                 db.collection("Households")
                     .document(evId)
                     .get()
             )

             val uyeler = householdSnapshot.get("uyeler") as? List<*>

             if (!householdSnapshot.exists() ||
                 uyeler?.contains(uid) != true
             ) {
                 throw Exception("Bu evin envanterine erişim yetkiniz yok.")
             }

             // 3. Gerçek envanteri Firestore'dan getir
             val inventorySnapshot = Tasks.await(
                 db.collection("Households")
                     .document(evId)
                     .collection("Inventory")
                     .get()
             )

             val dateFormat = SimpleDateFormat(
                 "yyyy-MM-dd",
                 Locale.forLanguageTag("tr-TR")
             )

             val today = dateFormat.format(Date())

             val calendar = Calendar.getInstance().apply {
                 add(Calendar.DAY_OF_YEAR, 7)
             }

             val sevenDaysLater = dateFormat.format(calendar.time)

             // 4. Envanter ürünlerini hazırla
             val allIngredients = inventorySnapshot.documents.mapNotNull { doc ->

                 val data = doc.data ?: return@mapNotNull null

                 val name = data["urunAdi"] as? String
                     ?: return@mapNotNull null

                 val quantity = (data["miktar"] as? Number)?.toDouble()
                     ?: return@mapNotNull null

                 val unit = data["birim"] as? String ?: "ADET"

                 val expirationDate =
                     (data["sonTuketimTarihi"] as? String)
                         ?.takeIf {
                             Regex("\\d{4}-\\d{2}-\\d{2}").matches(it)
                         }

                 if (name.isBlank() || quantity <= 0) {
                     return@mapNotNull null
                 }

                 mapOf<String, Any?>(
                     "id" to doc.id,
                     "name" to name.trim(),
                     "quantity" to quantity,
                     "unit" to unit,
                     "expirationDate" to expirationDate
                 )
             }

             // Tarihi geçmiş ürünleri çıkar
             val usableIngredients = allIngredients.filter { item ->
                 val expirationDate = item["expirationDate"] as? String
                 expirationDate == null || expirationDate >= today
             }

             if (usableIngredients.isEmpty()) {
                 throw Exception("Kullanılabilir envanter ürünü bulunamadı.")
             }

             // 5. Son 7 gün içinde tarihi yaklaşan ürünleri bul
             val nearExpiryIngredients = usableIngredients.filter { item ->
                 val expirationDate = item["expirationDate"] as? String

                 expirationDate != null &&
                         expirationDate >= today &&
                         expirationDate <= sevenDaysLater
             }

             if (mode.value == "expiring_soon" &&
                 nearExpiryIngredients.isEmpty()
             ) {
                 throw Exception(
                     "Önümüzdeki 7 gün içinde tarihi yaklaşan ürün bulunamadı."
                 )
             }

             // 6. Gemini için envanter metnini hazırla
             val ingredientList = usableIngredients.joinToString("\n") { item ->

                 val expiry = item["expirationDate"] as? String

                 "- ${item["name"]}: ${item["quantity"]} ${item["unit"]}" +
                         if (expiry != null) ", son tüketim tarihi: $expiry"
                         else ""
             }

             val nearExpiryList = nearExpiryIngredients.joinToString("\n") { item ->
                 "- ${item["name"]}: ${item["quantity"]} ${item["unit"]}, " +
                         "tarih: ${item["expirationDate"]}"
             }

             // 7. Tarif moduna göre talimatları belirle
             val modeInstructions = when (mode.value) {

                 "in_stock" -> """
                    Yalnızca evde bulunan ürünleri kullan.
                    Eksik malzeme önerme.
                    Her tarifin bütün malzemeleri mevcut stoktan karşılanabilmeli.
                """

                 "missing_items" -> """
                    Evdeki ürünleri öncelikli kullan.
                    Her tarifte en fazla 3 eksik malzeme bulunabilir.
                    Eksik malzemeleri açıkça belirt.
                """

                 "expiring_soon" -> """
                    Bugünün tarihi: $today.

                    Her tarifte tarihi önümüzdeki 7 gün içinde dolacak
                    ürünlerden en az birini kullan.

                    Tarihi geçmiş ürünleri kesinlikle kullanma.
                """

                 else -> throw Exception("Geçersiz tarif modu.")
             }

             // 8. Firebase AI Logic modelini başlat
             val model = Firebase.ai(
                 backend = GenerativeBackend.googleAI()
             ).generativeModel(
                 modelName = "gemini-3.5-flash-lite",
                 generationConfig = generationConfig {
                     responseMimeType = "application/json"
                 }
             )

             // 9. Gemini'ye tarif isteği gönder
             val prompt = """
                Sen Kitch In adlı mutfak uygulamasının yemek asistanısın.

                Bugünün tarihi: $today

                Kullanıcının gerçek mutfak envanteri:

                $ingredientList

                Son 7 gün içinde tarihi yaklaşan ürünler:

                ${nearExpiryList.ifBlank { "Yaklaşan tarihli ürün bulunmuyor." }}

                TARİF MODU:

                $modeInstructions

                $servings kişilik tam 3 farklı yemek tarifi öner.

                Her tarif için:
                - Yemek adı
                - Kısa açıklama
                - Hazırlanma süresi
                - Malzemeler ve miktarları
                - Hazırlanış adımları

                Türkçe cevap ver.
                Sadece geçerli JSON döndür.
                Markdown kullanma.

                JSON formatı:

                {
                  "recipes": [
                    {
                      "title": "Yemek adı",
                      "description": "Kısa açıklama",
                      "preparationTimeMinutes": 20,
                      "ingredients": [
                        {
                          "name": "Domates",
                          "quantity": 2,
                          "unit": "adet"
                        }
                      ],
                      "steps": [
                        "Birinci adım",
                        "İkinci adım"
                      ]
                    }
                  ]
                }
            """.trimIndent()

             val response = model.generateContent(prompt)

             val responseText = response.text
                 ?: throw Exception("Gemini boş cevap döndürdü.")

             // 10. Gemini cevabını JSON olarak oku
             val json = JSONObject(responseText)

             val rawRecipes = json.optJSONArray("recipes")
                 ?: throw Exception("Geçersiz tarif JSON formatı.")

             val nearExpiryIds = nearExpiryIngredients.mapNotNull {
                 it["id"] as? String
             }.toSet()

             // 11. Ürün adlarını karşılaştırmak için normalleştir
             fun normalize(value: String): String {
                 return Normalizer.normalize(
                     value.lowercase(Locale.forLanguageTag("tr-TR")),
                     Normalizer.Form.NFD
                 )
                     .replace(Regex("\\p{Mn}+"), "")
                     .replace("ı", "i")
                     .trim()
                     .replace(Regex("\\s+"), " ")
             }

             // 12. Birimleri ortak ölçüye dönüştür
             fun toBaseAmount(
                 quantity: Double,
                 unit: String
             ): Pair<String, Double>? {

                 val definition = when (normalize(unit)) {

                     "litre", "l", "lt" -> "volume" to 1000.0
                     "ml", "mililitre" -> "volume" to 1.0
                     "su bardagi" -> "volume" to 200.0
                     "cay bardagi" -> "volume" to 100.0
                     "yemek kasigi" -> "volume" to 15.0
                     "tatli kasigi" -> "volume" to 10.0
                     "cay kasigi" -> "volume" to 5.0

                     "kg", "kilogram" -> "mass" to 1000.0
                     "g", "gr", "gram" -> "mass" to 1.0

                     "adet", "tane" -> "count" to 1.0

                     else -> null
                 }

                 return definition?.let {
                     it.first to quantity * it.second
                 }
             }

             // 13. Tarifleri gerçek envanterle eşleştir
             val recipes = mutableListOf<Recipe>()

             for (recipeIndex in 0 until rawRecipes.length()) {

                 val recipeData = rawRecipes.optJSONObject(recipeIndex)
                     ?: continue

                 val title = recipeData.optString("title")
                     .takeIf { it.isNotBlank() }
                     ?: continue

                 val rawIngredients = recipeData.optJSONArray("ingredients")
                     ?: continue

                 if (rawIngredients.length() == 0 ||
                     rawIngredients.length() > 50
                 ) {
                     continue
                 }

                 val parsedIngredients = mutableListOf<RecipeIngredient>()
                 var invalidRecipe = false

                 for (ingredientIndex in 0 until rawIngredients.length()) {

                     val item = rawIngredients.optJSONObject(ingredientIndex)

                     if (item == null) {
                         invalidRecipe = true
                         break
                     }

                     val name = item.optString("name").trim()
                     val quantity = item.optDouble(
                         "quantity",
                         Double.NaN
                     )
                     val unit = item.optString("unit").trim()

                     if (name.isBlank() ||
                         unit.isBlank() ||
                         !quantity.isFinite() ||
                         quantity <= 0
                     ) {
                         invalidRecipe = true
                         break
                     }

                     // Gerçek stokta yeterli miktar var mı?
                     val matchedInventory = usableIngredients.firstOrNull { stock ->

                         val stockName = stock["name"] as String
                         val stockUnit = stock["unit"] as String
                         val stockQuantity = stock["quantity"] as Double

                         if (normalize(stockName) != normalize(name)) {
                             return@firstOrNull false
                         }

                         val stockBase = toBaseAmount(
                             stockQuantity,
                             stockUnit
                         )

                         val requiredBase = toBaseAmount(
                             quantity,
                             unit
                         )

                         if (stockBase != null && requiredBase != null) {

                             stockBase.first == requiredBase.first &&
                                     stockBase.second + 0.000001 >= requiredBase.second

                         } else {

                             normalize(stockUnit) == normalize(unit) &&
                                     stockQuantity >= quantity
                         }
                     }

                     parsedIngredients.add(
                         RecipeIngredient(
                             name = name,
                             quantity = quantity,
                             unit = unit,
                             fromInventory = matchedInventory != null,
                             inventoryId = matchedInventory?.get("id") as? String
                         )
                     )
                 }

                 if (invalidRecipe) continue

                 val missingItems = parsedIngredients
                     .filter { !it.fromInventory }
                     .map { it.name }
                     .distinct()

                 // Evdekiler modunda eksik ürün kabul etme
                 if (mode.value == "in_stock" && missingItems.isNotEmpty()) {
                     continue
                 }

                 // Eksik ürün modunda en fazla 3 eksik ürün
                 if (mode.value == "missing_items" &&
                     missingItems.size > 3
                 ) {
                     continue
                 }

                 // Tarihi yaklaşan ürün modunda en az bir uygun ürünü kullan
                 if (mode.value == "expiring_soon") {

                     val usesExpiringProduct = parsedIngredients.any { ingredient ->
                         ingredient.inventoryId != null &&
                                 ingredient.inventoryId in nearExpiryIds
                     }

                     if (!usesExpiringProduct) continue
                 }

                 val rawSteps = recipeData.optJSONArray("steps")
                     ?: continue

                 val steps = (0 until rawSteps.length()).mapNotNull {
                     rawSteps.optString(it).takeIf { step ->
                         step.isNotBlank()
                     }
                 }

                 if (steps.isEmpty() || steps.size != rawSteps.length()) {
                     continue
                 }

                 val preparationTime = recipeData.optInt(
                     "preparationTimeMinutes",
                     20
                 ).coerceIn(1, 240)

                 recipes.add(
                     Recipe(
                         title = title,
                         description = recipeData.optString("description"),
                         preparationTimeMinutes = preparationTime,
                         servings = servings,
                         ingredients = parsedIngredients,
                         missingItems = missingItems,
                         steps = steps,
                         confirmationId = UUID.randomUUID()
                             .toString()
                             .replace("-", "")
                     )
                 )

                 if (recipes.size == 3) break
             }

             if (recipes.isEmpty()) {
                 throw Exception(
                     "Gerçek envantere uygun tarif bulunamadı. Yeniden deneyin."
                 )
             }

             // 14. Sonucu ana arayüze gönder
             withContext(Dispatchers.Main) {
                 onResult(true, recipes, null)
             }

         } catch (error: Exception) {

             withContext(Dispatchers.Main) {
                 onResult(
                     false,
                     emptyList(),
                     error.localizedMessage ?: "Tarif oluşturulurken hata oluştu."
                 )
             }
         }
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

// Davet kodunu ayrı ve güvenli bir koleksiyonda sakla
val davetRef = db.collection("HouseholdInvites")
    .document(davetKodu)

batch.set(
    davetRef,
    mapOf("evId" to evId)
)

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
    fun davetKoduIleEveKatil(
    davetKodu: String,
    onResult: (Boolean, String?) -> Unit
) {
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

    // Davet kodunu ayrı koleksiyondan bul
    db.collection("HouseholdInvites")
        .document(temizKod)
        .get()
        .addOnSuccessListener { davetDoc ->

            if (!davetDoc.exists()) {
                onResult(false, "Geçersiz davet kodu.")
                return@addOnSuccessListener
            }

            val evId = davetDoc.getString("evId")

            if (evId.isNullOrBlank()) {
                onResult(false, "Davet kodunun ev bilgisi bulunamadı.")
                return@addOnSuccessListener
            }

            // Kullanıcının başka bir eve bağlı olup olmadığını kontrol et
            db.collection("Users")
                .document(uid)
                .get()
                .addOnSuccessListener { userDoc ->

                    val mevcutEvId = userDoc.getString("evId")

                    if (
                        !mevcutEvId.isNullOrBlank() &&
                        mevcutEvId != evId
                    ) {
                        onResult(
                            false,
                            "Zaten başka bir eve bağlısınız."
                        )
                        return@addOnSuccessListener
                    }

                    val evRef = db.collection("Households")
                        .document(evId)

                    val membershipRef = evRef
                        .collection("Memberships")
                        .document(uid)

                    val batch = db.batch()

                    // Katılım kaydı oluştur
                    batch.set(
                        membershipRef,
                        mapOf(
                            "uid" to uid,
                            "evId" to evId,
                            "davetKodu" to temizKod
                        )
                    )

                    // Kullanıcıyı evin üyelerine ekle
                    batch.update(
                        evRef,
                        "uyeler",
                        FieldValue.arrayUnion(uid)
                    )

                    // Kullanıcının ev bağlantısını güncelle
                    batch.set(
                        db.collection("Users").document(uid),
                        mapOf("evId" to evId),
                        SetOptions.merge()
                    )

                    batch.commit()
                        .addOnSuccessListener {
                            onResult(true, evId)
                        }
                        .addOnFailureListener { e ->
                            onResult(false, e.localizedMessage)
                        }
                }
                .addOnFailureListener { e ->
                    onResult(false, e.localizedMessage)
                }
        }
        .addOnFailureListener { e ->
            onResult(false, e.localizedMessage)
        }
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
