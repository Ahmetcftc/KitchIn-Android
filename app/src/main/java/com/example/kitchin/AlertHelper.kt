package com.example.kitchin

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object AlertHelper {

    private const val GUN_MILISANIYE = 24L * 60L * 60L * 1000L

    // Bugünün tarihini "YYYY-MM-DD" formatında döndürür
    fun bugununTarihiniAl(): String {
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return format.format(Date())
    }

    // "YYYY-MM-DD" formatındaki tarihi UTC gece yarısı milisaniyesine çevirir (geçersizse null)
    private fun tarihiMilisaniyeyeCevir(tarih: String?): Long? {
        val temiz = tarih?.trim().orEmpty()
        if (!Regex("""^\d{4}-\d{2}-\d{2}$""").matches(temiz)) return null

        return try {
            val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }
            format.parse(temiz)?.time
        } catch (_: Exception) {
            null
        }
    }

    // Envanter listesini tarayıp tüm stok ve son tüketim tarihi uyarılarını üretir
    fun uyarilariHesapla(
        envanter: List<InventoryItem>,
        yaklasanGunSiniri: Int = 7,
        bugunTarihi: String = bugununTarihiniAl()
    ): List<StockAlert> {
        val uyarilar = mutableListOf<StockAlert>()
        val bugunMs = tarihiMilisaniyeyeCevir(bugunTarihi)

        for (urun in envanter) {
            // 1. Stok kontrolü (Bitti veya Kritik Eşik Altı)
            if (urun.miktar <= 0.0) {
                uyarilar.add(
                    StockAlert(
                        urunId = urun.urunId,
                        urunAdi = urun.urunAdi,
                        tur = AlertType.BITTI,
                        mesaj = "${urun.urunAdi}: Stok tükendi!"
                    )
                )
            } else if (urun.kritikEsik != null && urun.miktar <= urun.kritikEsik) {
                uyarilar.add(
                    StockAlert(
                        urunId = urun.urunId,
                        urunAdi = urun.urunAdi,
                        tur = AlertType.AZ_KALDI,
                        mesaj = "${urun.urunAdi}: Az kaldı (${urun.miktar} ${urun.birim} • Sınır: ${urun.kritikEsik})"
                    )
                )
            }

            // 2. Son tüketim tarihi kontrolü (Tarihi geçti veya önümüzdeki N gün içinde)
            val sktMs = tarihiMilisaniyeyeCevir(urun.sonTuketimTarihi)
            if (sktMs != null && bugunMs != null) {
                val gunFarki = ((sktMs - bugunMs) / GUN_MILISANIYE).toInt()
                when {
                    gunFarki < 0 -> {
                        uyarilar.add(
                            StockAlert(
                                urunId = urun.urunId,
                                urunAdi = urun.urunAdi,
                                tur = AlertType.TARIHI_GECTI,
                                mesaj = "${urun.urunAdi}: Son tüketim tarihi ${-gunFarki} gün önce geçti (${urun.sonTuketimTarihi})"
                            )
                        )
                    }
                    gunFarki == 0 -> {
                        uyarilar.add(
                            StockAlert(
                                urunId = urun.urunId,
                                urunAdi = urun.urunAdi,
                                tur = AlertType.TARIHI_YAKLASIYOR,
                                mesaj = "${urun.urunAdi}: Son tüketim tarihi BUGÜN!"
                            )
                        )
                    }
                    gunFarki <= yaklasanGunSiniri -> {
                        uyarilar.add(
                            StockAlert(
                                urunId = urun.urunId,
                                urunAdi = urun.urunAdi,
                                tur = AlertType.TARIHI_YAKLASIYOR,
                                mesaj = "${urun.urunAdi}: Tüketim tarihine $gunFarki gün kaldı (${urun.sonTuketimTarihi})"
                            )
                        )
                    }
                }
            }
        }

        return uyarilar
    }
}