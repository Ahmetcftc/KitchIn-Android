package com.example.kitchin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun stokBittiginde_bittiUyarisiVerir() {
        val envanter = listOf(
            InventoryItem(urunId = "1", urunAdi = "Süt", miktar = 0.0, birim = "L")
        )
        val uyarilar = AlertHelper.uyarilariHesapla(envanter, bugunTarihi = "2026-12-08")
        assertEquals(1, uyarilar.size)
        assertEquals(AlertType.BITTI, uyarilar.first().tur)
    }

    @Test
    fun kritikEsikAltinda_azKaldiUyarisiVerir() {
        val envanter = listOf(
            InventoryItem(urunId = "2", urunAdi = "Yumurta", miktar = 2.0, birim = "ADET", kritikEsik = 4.0)
        )
        val uyarilar = AlertHelper.uyarilariHesapla(envanter, bugunTarihi = "2026-12-08")
        assertEquals(1, uyarilar.size)
        assertEquals(AlertType.AZ_KALDI, uyarilar.first().tur)
    }

    @Test
    fun kritikEsikUstunde_uyariVermez() {
        val envanter = listOf(
            InventoryItem(urunId = "3", urunAdi = "Peynir", miktar = 5.0, birim = "ADET", kritikEsik = 2.0)
        )
        val uyarilar = AlertHelper.uyarilariHesapla(envanter, bugunTarihi = "2026-12-08")
        assertTrue(uyarilar.isEmpty())
    }

    @Test
    fun tarihiYaklasanUrun_uyariVerir() {
        val envanter = listOf(
            InventoryItem(urunId = "4", urunAdi = "Yoğurt", miktar = 1.0, birim = "KG", sonTuketimTarihi = "2026-12-10")
        )
        val uyarilar = AlertHelper.uyarilariHesapla(envanter, bugunTarihi = "2026-12-08")
        assertEquals(1, uyarilar.size)
        assertEquals(AlertType.TARIHI_YAKLASIYOR, uyarilar.first().tur)
    }

    @Test
    fun tarihiGecenUrun_tarihiGectiUyarisiVerir() {
        val envanter = listOf(
            InventoryItem(urunId = "5", urunAdi = "Domates", miktar = 2.0, birim = "KG", sonTuketimTarihi = "2026-12-05")
        )
        val uyarilar = AlertHelper.uyarilariHesapla(envanter, bugunTarihi = "2026-12-08")
        assertEquals(1, uyarilar.size)
        assertEquals(AlertType.TARIHI_GECTI, uyarilar.first().tur)
    }

    @Test
    fun tarihUzakIse_uyariVermez() {
        val envanter = listOf(
            InventoryItem(urunId = "6", urunAdi = "Makarna", miktar = 3.0, birim = "PAKET", sonTuketimTarihi = "2026-12-25")
        )
        val uyarilar = AlertHelper.uyarilariHesapla(envanter, bugunTarihi = "2026-12-08")
        assertTrue(uyarilar.isEmpty())
    }

    @Test
    fun normalSohbetMesaji_alisverisIstegiIcermez() {
        val mesaj = ChatMessage(mesajId = "m1", gonderenAd = "Ali", metin = "Merhaba")
        assertTrue(mesaj.istenenUrun.isBlank())
        assertFalse(mesaj.alisveriseEklendiMi)
    }
}