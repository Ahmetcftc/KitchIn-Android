package com.example.kitchin

import java.util.UUID

// Kullanıcı bilgisi (Firestore: Users/{userId})
data class User(
    val userId: String = "",
    val ad: String = "",
    val email: String = "",
    val evId: String = "",
    val fcmToken: String = ""
)

// Ortak ev / mutfak bilgisi (Firestore: Households/{evId})
data class Household(
    val evId: String = "",
    val aileAdi: String = "",
    val davetKodu: String = "",
    val uyeler: List<String> = emptyList()
)

// Ortak envanterdeki ürün (Firestore: Households/{evId}/Inventory/{urunId})
// Not: sonTuketimTarihi formatı "YYYY-MM-DD" (ör. "2026-12-05") olmalıdır.
data class InventoryItem(
    val urunId: String = "",
    val urunAdi: String = "",
    val miktar: Double = 0.0,
    val birim: String = "ADET",
    val sonTuketimTarihi: String? = null,
    val konum: String = "Buzdolabı", // "Buzdolabı", "Kiler", "Dondurucu"
    val kritikEsik: Double? = null    // İsteğe bağlı "az kaldı" uyarı sınırı
)

// Ortak alışveriş listesindeki ürün (Firestore: Households/{evId}/ShoppingList/{listeId})
data class ShoppingItem(
    val listeId: String = "",
    val urunAdi: String = "",
    val miktar: Double = 1.0,
    val birim: String = "ADET",
    val durum: String = "Alınacak",   // "Alınacak" veya "Alındı"
    val ekleyenUye: String = ""
)

// AI tarafından üretilen tarifin malzemesi
data class RecipeIngredient(
    val name: String = "",
    val quantity: Double = 0.0,
    val unit: String = "",
    val fromInventory: Boolean = false,
    val inventoryId: String? = null
)

// Gemini tarafından üretilen tarif
data class Recipe(
    val title: String = "",
    val description: String = "",
    val preparationTimeMinutes: Int = 0,
    val servings: Int = 2,
    val ingredients: List<RecipeIngredient> = emptyList(),
    val missingItems: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val confirmationId: String = UUID.randomUUID().toString()
)

// Tarif üretme modları
enum class RecipeMode(val value: String) {
    IN_STOCK("in_stock"),
    MISSING_ITEMS("missing_items"),
    EXPIRING_SOON("expiring_soon")
}

// Aile sohbeti mesajı (Firestore: Households/{evId}/Messages/{mesajId})
// Aile sohbeti mesajı (Firestore: Households/{evId}/Messages/{mesajId})
data class ChatMessage(
    val mesajId: String = "",
    val gonderenId: String = "",
    val gonderenAd: String = "",
    val metin: String = "",
    val zamanDamgasi: Long = 0L,
    val istenenUrun: String = "",
    val istenenMiktar: Double = 1.0,
    val istenenBirim: String = "ADET",
    val alisveriseEklendiMi: Boolean = false
)

// Kritik stok ve yaklaşan son tüketim tarihi uyarı türleri
enum class AlertType {
    BITTI,
    AZ_KALDI,
    TARIHI_GECTI,
    TARIHI_YAKLASIYOR
}

// Kullanıcıya gösterilecek tek bir uyarı kaydı
data class StockAlert(
    val urunId: String = "",
    val urunAdi: String = "",
    val tur: AlertType = AlertType.AZ_KALDI,
    val mesaj: String = ""
)