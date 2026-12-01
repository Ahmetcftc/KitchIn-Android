package com.example.kitchin

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class AuthManager {
    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()

    // Şu an giriş yapmış kullanıcının ID'sini döndürür (yoksa null)
    fun aktifKullaniciId(): String? = auth.currentUser?.uid

    // Kullanıcı giriş yapmış mı kontrolü
    fun girisYapilmisMi(): Boolean = auth.currentUser != null

    // Yeni kullanıcı kaydı + Firestore Users koleksiyonuna kayıt
    fun kayitOl(
        ad: String,
        email: String,
        sifre: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val temizAd = ad.trim()
        val temizEmail = email.trim()

        if (temizAd.isEmpty()) {
            onResult(false, "Lütfen adınızı girin.")
            return
        }
        if (temizEmail.isEmpty() || sifre.length < 6) {
            onResult(false, "Geçerli bir e-posta ve en az 6 karakterli şifre girin.")
            return
        }

        auth.createUserWithEmailAndPassword(temizEmail, sifre)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val uid = auth.currentUser?.uid
                    if (uid == null) {
                        onResult(false, "Kullanıcı ID alınamadı.")
                        return@addOnCompleteListener
                    }

                    val yeniKullanici = User(
                        userId = uid,
                        ad = temizAd,
                        email = temizEmail,
                        evId = "" // Henüz bir eve katılmadı
                    )

                    db.collection("Users").document(uid)
                        .set(yeniKullanici)
                        .addOnSuccessListener {
                            onResult(true, uid)
                        }
                        .addOnFailureListener { e ->
                            onResult(false, "Kullanıcı profili kaydedilemedi: ${e.localizedMessage}")
                        }
                } else {
                    onResult(false, task.exception?.localizedMessage ?: "Kayıt başarısız.")
                }
            }
    }

    // Mevcut kullanıcı girişi
    fun girisYap(
        email: String,
        sifre: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val temizEmail = email.trim()
        if (temizEmail.isEmpty() || sifre.isEmpty()) {
            onResult(false, "E-posta ve şifre boş bırakılamaz.")
            return
        }

        auth.signInWithEmailAndPassword(temizEmail, sifre)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    onResult(true, auth.currentUser?.uid)
                } else {
                    onResult(false, task.exception?.localizedMessage ?: "Giriş başarısız.")
                }
            }
    }

    // Aktif kullanıcının Firestore'daki bilgilerini (ad, evId vb.) getirir
    fun kullaniciBilgisiniGetir(onResult: (User?) -> Unit) {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            onResult(null)
            return
        }

        db.collection("Users").document(uid)
            .get()
            .addOnSuccessListener { snapshot ->
                onResult(snapshot.toObject(User::class.java))
            }
            .addOnFailureListener {
                onResult(null)
            }
    }

    // Çıkış yap
    fun cikisYap() {
        auth.signOut()
    }
}