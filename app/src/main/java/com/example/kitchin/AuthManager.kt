package com.example.kitchin

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class AuthManager {
    private fun kullaniciProfiliniHazirla(
        uid: String,
        email: String,
        ad: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val userRef = db.collection("Users").document(uid)

        userRef.get()
            .addOnSuccessListener { snapshot ->

                // Kullanıcının profili zaten varsa tekrar oluşturma.
                if (snapshot.exists()) {
                    onResult(true, null)
                    return@addOnSuccessListener
                }

                // Henüz bir eve bağlı olmayan kullanıcı profili.
                val yeniProfil = hashMapOf(
                    "userId" to uid,
                    "ad" to ad,
                    "email" to email,
                    "evId" to ""
                )

                userRef.set(yeniProfil)
                    .addOnSuccessListener {
                        onResult(true, null)
                    }
                    .addOnFailureListener { error ->
                        onResult(
                            false,
                            "Users kaydı oluşturulamadı: ${error.localizedMessage}"
                        )
                    }
            }
            .addOnFailureListener { error ->
                onResult(
                    false,
                    "Kullanıcı profili kontrol edilemedi: ${error.localizedMessage}"
                )
            }
    }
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

                if (!task.isSuccessful) {
                    onResult(
                        false,
                        task.exception?.localizedMessage ?: "Kayıt başarısız."
                    )
                    return@addOnCompleteListener
                }

                val firebaseUser = task.result?.user

                if (firebaseUser == null) {
                    onResult(false, "Kullanıcı ID alınamadı.")
                    return@addOnCompleteListener
                }

                kullaniciProfiliniHazirla(
                    uid = firebaseUser.uid,
                    email = temizEmail,
                    ad = temizAd
                ) { success, message ->

                    if (success) {
                        onResult(true, firebaseUser.uid)
                    } else {
                        onResult(
                            false,
                            "Hesap oluşturuldu ancak Users kaydı tamamlanamadı: $message. Aynı e-posta ile tekrar kayıt olmayın; Giriş Yap bölümünü kullanın."
                        )
                    }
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

                if (!task.isSuccessful) {
                    onResult(
                        false,
                        task.exception?.localizedMessage ?: "Giriş başarısız."
                    )
                    return@addOnCompleteListener
                }

                val firebaseUser = auth.currentUser

                if (firebaseUser == null) {
                    onResult(false, "Kullanıcı bilgisi alınamadı.")
                    return@addOnCompleteListener
                }

                val kullaniciEmail = firebaseUser.email ?: temizEmail

                val kullaniciAdi =
                    firebaseUser.displayName
                        ?: kullaniciEmail.substringBefore("@")

                // Users belgesi yoksa oluştur, varsa mevcut ev bağlantısını koru.
                kullaniciProfiliniHazirla(
                    uid = firebaseUser.uid,
                    email = kullaniciEmail,
                    ad = kullaniciAdi
                ) { success, message ->

                    if (success) {
                        onResult(true, firebaseUser.uid)
                    } else {
                        onResult(false, message)
                    }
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