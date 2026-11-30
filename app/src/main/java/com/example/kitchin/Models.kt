package com.example.kitchin

// Kullanıcı bilgisi (Firestore: Users/{userId})
data class User(
    val userId: String = "",
    val ad: String = "",
    val email: String = "",
    val evId: String = ""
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