
import { setGlobalOptions } from "firebase-functions";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { defineSecret } from "firebase-functions/params";
import { GoogleGenAI } from "@google/genai";
import { getApps, initializeApp } from "firebase-admin/app";
import { getFirestore } from "firebase-admin/firestore";

// Firebase Admin bağlantısı
if (getApps().length === 0) {
  initializeApp();
}

const db = getFirestore();

setGlobalOptions({ maxInstances: 10 });

const geminiApiKey = defineSecret("GEMINI_API_KEY");

type RecipeMode =
  | "in_stock"
  | "missing_items"
  | "expiring_soon";

interface Ingredient {
  inventoryId: string;
  name: string;
  quantity: number;
  unit: string;
  expirationDate?: string;
}

// Firebase bağlantı testi
export const testConnection = onCall(() => {
  return {
    success: true,
    message: "Kitch In Cloud Functions çalışıyor!",
    serverTime: new Date().toISOString(),
  };
});

// AI tarif üretme sistemi

export const generateRecipes = onCall(
  { secrets: [geminiApiKey], timeoutSeconds: 60 },
  async (request) => {

    // 1. Kullanıcı giriş yapmış mı?
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Tarif oluşturmak için giriş yapmalısınız."
      );
    }

    const uid = request.auth.uid;
    const apiKey = geminiApiKey.value();

    if (!apiKey) {
      throw new HttpsError(
        "failed-precondition",
        "Gemini API anahtarı bulunamadı."
      );
    }

    // 2. Tarif modunu kontrol et
    const mode = request.data?.mode as RecipeMode;

    const validModes: RecipeMode[] = [
      "in_stock",
      "missing_items",
      "expiring_soon",
    ];

    if (!validModes.includes(mode)) {
      throw new HttpsError(
        "invalid-argument",
        "Geçersiz tarif modu."
      );
    }

    // 3. Porsiyon sayısını kontrol et
    const servings = Number(request.data?.servings ?? 2);

    if (
      !Number.isInteger(servings) ||
      servings < 1 ||
      servings > 12
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Porsiyon sayısı 1 ile 12 arasında olmalıdır."
      );
    }

    // 4. Kullanıcının evini bul
    const userSnapshot = await db
      .collection("Users")
      .doc(uid)
      .get();

    if (!userSnapshot.exists) {
      throw new HttpsError(
        "not-found",
        "Kullanıcı kaydı bulunamadı."
      );
    }

    const evId = userSnapshot.data()?.evId;

    if (typeof evId !== "string" || !evId.trim()) {
      throw new HttpsError(
        "failed-precondition",
        "Kullanıcının bir eve bağlantısı bulunmuyor."
      );
    }

    // 5. Ev üyeliğini doğrula
    const householdSnapshot = await db
      .collection("Households")
      .doc(evId)
      .get();

    if (!householdSnapshot.exists) {
      throw new HttpsError(
        "not-found",
        "Ev kaydı bulunamadı."
      );
    }

    const uyeler: unknown = householdSnapshot.data()?.uyeler;

    if (!Array.isArray(uyeler) || !uyeler.includes(uid)) {
      throw new HttpsError(
        "permission-denied",
        "Bu evin envanterine erişim yetkiniz yok."
      );
    }

    // 6. Gerçek envanteri Firestore'dan oku
    const inventorySnapshot = await db
      .collection("Households")
      .doc(evId)
      .collection("Inventory")
      .get();

    const allIngredients: Ingredient[] =
      inventorySnapshot.docs.flatMap((doc): Ingredient[] => {
        const data = doc.data();

        const name =
          typeof data.urunAdi === "string"
            ? data.urunAdi.trim()
            : "";

        const quantity = Number(data.miktar);

        const unit =
          typeof data.birim === "string" && data.birim.trim()
            ? data.birim.trim()
            : "ADET";

        let expirationDate: string | undefined;

        if (
          typeof data.sonTuketimTarihi === "string" &&
          data.sonTuketimTarihi.trim()
        ) {
          expirationDate = data.sonTuketimTarihi.trim();

          const validDate =
            /^\d{4}-\d{2}-\d{2}$/.test(expirationDate) &&
            !Number.isNaN(
              new Date(`${expirationDate}T00:00:00.000Z`).getTime()
            ) &&
            new Date(`${expirationDate}T00:00:00.000Z`)
              .toISOString()
              .slice(0, 10) === expirationDate;

          if (!validDate) {
            throw new HttpsError(
              "failed-precondition",
              `${name || doc.id} ürününün son tüketim tarihi hatalı.`
            );
          }
        }

        if (
          !name ||
          !Number.isFinite(quantity) ||
          quantity <= 0
        ) {
          return [];
        }

        return [{
          name,
          quantity,
          unit,
          inventoryId: doc.id,
          ...(expirationDate ? { expirationDate } : {}),
        }];
      });

    if (allIngredients.length === 0) {
      throw new HttpsError(
        "failed-precondition",
        "Evin envanterinde kullanılabilir ürün bulunamadı."
      );
    }

    // 7. Türkiye tarihini hesapla
    const dateParts = new Intl.DateTimeFormat("en-US", {
      timeZone: "Europe/Istanbul",
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
    }).formatToParts(new Date());

    const getPart = (type: string) =>
      dateParts.find((part) => part.type === type)?.value ?? "";

    const today =
      `${getPart("year")}-${getPart("month")}-${getPart("day")}`;

    const sevenDaysLaterDate = new Date(
      `${today}T00:00:00.000Z`
    );

    sevenDaysLaterDate.setUTCDate(
      sevenDaysLaterDate.getUTCDate() + 7
    );

    const sevenDaysLater =
      sevenDaysLaterDate.toISOString().slice(0, 10);

    // 8. Tarihi geçmiş ürünleri kullanılabilir envanterden çıkar
    const usableIngredients = allIngredients.filter(
      (item) =>
        !item.expirationDate ||
        item.expirationDate >= today
    );

    // Yaklaşan tarihli ürünleri bul
    const nearExpiryIngredients = usableIngredients
      .filter((item) =>
        item.expirationDate !== undefined &&
        item.expirationDate <= sevenDaysLater
      )
      .sort((a, b) =>
        (a.expirationDate ?? "").localeCompare(
          b.expirationDate ?? ""
        )
      );

    if (usableIngredients.length === 0) {
      throw new HttpsError(
        "failed-precondition",
        "Kullanılabilir ürün bulunamadı. Envanterdeki ürünlerin tarihlerini kontrol edin."
      );
    }

    if (
      mode === "expiring_soon" &&
      nearExpiryIngredients.length === 0
    ) {
      throw new HttpsError(
        "failed-precondition",
        "Önümüzdeki 7 gün içinde tarihi yaklaşan ürün bulunamadı."
      );
    }

    // 9. Envanteri Gemini için hazırla
    const ingredientList = usableIngredients
      .map((item) =>
        `- ${item.name}: ${item.quantity} ${item.unit}` +
        (item.expirationDate
          ? `, son tüketim tarihi: ${item.expirationDate}`
          : "")
      )
      .join("\n");

    const nearExpiryList = nearExpiryIngredients
      .map((item) =>
        `- ${item.name}: ${item.quantity} ${item.unit}, tarih: ${item.expirationDate}`
      )
      .join("\n");

    // 10. Türkçe ürün isimlerini karşılaştırmak için normalleştir
   const normalize = (value: string): string =>
  value
    .toLocaleLowerCase("tr-TR")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/ı/g, "i")
    .trim()
    .replace(/\s+/g, " ");


const toBaseAmount = (
  quantity: number,
  unit: string
): { dimension: string; amount: number } | null => {

  const normalizedUnit = normalize(unit);

  const definitions: Record<
    string,
    { dimension: string; factor: number }
  > = {
    // Hacim: temel birim ml
    "litre": { dimension: "volume", factor: 1000 },
    "l": { dimension: "volume", factor: 1000 },
    "lt": { dimension: "volume", factor: 1000 },
    "ml": { dimension: "volume", factor: 1 },
    "mililitre": { dimension: "volume", factor: 1 },
    "su bardagi": { dimension: "volume", factor: 200 },
    "cay bardagi": { dimension: "volume", factor: 100 },
    "yemek kasigi": { dimension: "volume", factor: 15 },
    "tatli kasigi": { dimension: "volume", factor: 10 },
    "cay kasigi": { dimension: "volume", factor: 5 },

    // Kütle: temel birim gram
    "kg": { dimension: "mass", factor: 1000 },
    "kilogram": { dimension: "mass", factor: 1000 },
    "g": { dimension: "mass", factor: 1 },
    "gr": { dimension: "mass", factor: 1 },
    "gram": { dimension: "mass", factor: 1 },

    // Adet bazlı ürünler
    "adet": { dimension: "count", factor: 1 },
    "tane": { dimension: "count", factor: 1 }
  };

  const definition = definitions[normalizedUnit];

  if (!definition) {
    return null;
  }

  return {
    dimension: definition.dimension,
    amount: quantity * definition.factor
  };
};
    const modeInstructions: Record<RecipeMode, string> = {
      in_stock: `
        Yalnızca evde bulunan ürünleri kullan.
        Eksik malzeme ekleme.
        Her tarifin bütün malzemeleri envanterden karşılanabilmeli.
      `,

      missing_items: `
        Evdeki ürünleri öncelikli kullan.
        Her tarifte en fazla 3 eksik malzeme bulunabilir.
        Gerçekten envanterde bulunmayan ürünleri öner.
      `,

      expiring_soon: `
        Bugünün tarihi: ${today}.

        Her tarifte son 7 gün içinde tarihi yaklaşan
        ürünlerden en az birini kullan.

        Tarihi geçmiş ürünleri kesinlikle kullanma.
      `,
    };

    try {
      // 11. Gemini'ye gerçek envanteri gönder
      const ai = new GoogleGenAI({ apiKey });

      const response = await ai.models.generateContent({
        model: "gemini-3.5-flash-lite",

        contents: `
          Sen Kitch In adlı mutfak uygulamasının yemek asistanısın.

          Bugünün tarihi: ${today}

          Kullanıcının gerçek mutfak envanteri:
          ${ingredientList}

          Son 7 gün içinde tarihi yaklaşan ürünler:
          ${nearExpiryList || "Yaklaşan tarihli ürün bulunmuyor."}

          Tarif modu:
          ${modeInstructions[mode]}

          ${servings} kişilik tam 3 farklı tarif öner.

          Her tarifte:
          - Başlık
          - Açıklama
          - Hazırlanma süresi
          - Malzeme isimleri ve miktarları
          - Eksik malzemeler
          - Hazırlanış adımları

          Sadece geçerli JSON döndür. Markdown kullanma.
          Türkçe cevap ver.

          İstenen JSON yapısı:
          {
            "recipes": [
              {
                "title": "Yemek adı",
                "description": "Açıklama",
                "preparationTimeMinutes": 20,
                "servings": ${servings},
                "ingredients": [
                  {
                    "name": "Malzeme",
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
        `,

        config: {
          httpOptions: {
            timeout: 25000,
            retryOptions: {
              attempts: 1,
            },
          },
          maxOutputTokens: 3500,
          responseMimeType: "application/json",
        },
      });

      // 12. Gemini cevabını JSON olarak oku
      const responseText = response.text?.trim();

      if (!responseText) {
        throw new Error("Gemini boş cevap döndürdü.");
      }

      const result: unknown = JSON.parse(responseText);

      if (
        typeof result !== "object" ||
        result === null ||
        !Array.isArray(
          (result as Record<string, unknown>).recipes
        )
      ) {
        throw new Error("Geçersiz tarif JSON formatı.");
      }

      const rawRecipes = (
        result as { recipes: unknown[] }
      ).recipes;
if (rawRecipes.length === 0) {
  throw new Error("Gemini geçerli tarif döndürmedi.");
}

const limitedRecipes = rawRecipes.slice(0, 3);

      // 13. AI cevabını gerçek envanterle karşılaştır
      const recipes = limitedRecipes.map((rawRecipe) => {
        if (
          typeof rawRecipe !== "object" ||
          rawRecipe === null
        ) {
          throw new Error("Geçersiz tarif verisi.");
        }

        const recipe = rawRecipe as Record<string, unknown>;

        const title =
          typeof recipe.title === "string"
            ? recipe.title.trim()
            : "";

        const description =
          typeof recipe.description === "string"
            ? recipe.description.trim()
            : "";

        const rawItems = recipe.ingredients;

        if (
          !title ||
          !Array.isArray(rawItems) ||
          !Array.isArray(recipe.steps) ||
          recipe.steps.some((step) => typeof step !== "string")
        ) {
          throw new Error("Tarif alanları eksik veya hatalı.");
        }

        const recipeIngredients = rawItems.map((rawItem) => {
          if (
            typeof rawItem !== "object" ||
            rawItem === null
          ) {
            throw new Error("Geçersiz tarif malzemesi.");
          }

          const item = rawItem as Record<string, unknown>;

          const name =
            typeof item.name === "string"
              ? item.name.trim()
              : "";

          const quantity = Number(item.quantity);

          const unit =
            typeof item.unit === "string"
              ? item.unit.trim()
              : "";

          if (
            !name ||
            !unit ||
            !Number.isFinite(quantity) ||
            quantity <= 0
          ) {
            throw new Error("Tarif malzemesi bilgileri hatalı.");
          }

          // Ürünün adı, birimi ve yeterli miktarı gerçekten var mı?
          
const matchedInventory = usableIngredients.find(
  (inventoryItem) => {

    // Önce ürün adını karşılaştır
    if (
      normalize(inventoryItem.name) !== normalize(name)
    ) {
      return false;
    }

    // Envanterdeki miktarı temel birime dönüştür
    const stock = toBaseAmount(
      inventoryItem.quantity,
      inventoryItem.unit
    );

    // Tarifin istediği miktarı temel birime dönüştür
    const required = toBaseAmount(
      quantity,
      unit
    );

    // İki birim de biliniyorsa dönüşüm yap
    if (stock && required) {
      return (
        stock.dimension === required.dimension &&
        stock.amount + 0.000001 >= required.amount
      );
    }

    // Bilinmeyen birimlerde yalnızca birebir eşleşme
    return (
      normalize(inventoryItem.unit) === normalize(unit) &&
      inventoryItem.quantity >= quantity
    );
  }
);

        return {
  name,
  quantity,
  unit,
  fromInventory: Boolean(matchedInventory),
  inventoryId: matchedInventory?.inventoryId ?? null,
};
        });
        const missingItems = [
          ...new Set(
            recipeIngredients
              .filter((item) => !item.fromInventory)
              .map((item) => item.name)
          ),
        ];

        // Evdekilerle tarif modunda eksik ürün kabul etme
        if (
          mode === "in_stock" &&
          missingItems.length > 0
        ) {
          throw new HttpsError(
            "failed-precondition",
            "AI envanterde bulunmayan malzemeler önerdi. Yeniden deneyin."
          );
        }

        // Son kullanma tarihi modunda her tarif yaklaşan tarihli
        // en az bir ürünü gerçekten kullanmalı
        if (mode === "expiring_soon") {
          const usesExpiringProduct =
            recipeIngredients.some((recipeItem) =>
              nearExpiryIngredients.some(
                (inventoryItem) =>
                  normalize(inventoryItem.name) === normalize(recipeItem.name) &&
                  normalize(inventoryItem.unit) === normalize(recipeItem.unit) &&
                  inventoryItem.quantity >= recipeItem.quantity
              )
            );

          if (!usesExpiringProduct) {
            throw new HttpsError(
              "failed-precondition",
              "Tariflerden biri tarihi yaklaşan ürün kullanmıyor. Yeniden deneyin."
            );
          }
        }

        const preparationTime = Number(
          recipe.preparationTimeMinutes
        );

        return {
          title,
          description,
          preparationTimeMinutes:
            Number.isFinite(preparationTime) &&
            preparationTime > 0
              ? preparationTime
              : 20,
          servings,
          ingredients: recipeIngredients,
          missingItems,
          steps: recipe.steps as string[],
        };
      });

      return {
        success: true,
        model: "gemini-3.5-flash-lite",
        mode,
        evId,
        recipes,
      };

    } catch (error) {
      console.error("Tarif üretme hatası:", error);

      if (error instanceof HttpsError) {
        throw error;
      }

      throw new HttpsError(
        "internal",
        "Gerçek envantere göre tarifler oluşturulamadı."
      );
    }
  }
);


// Kullanıcının kendi evinin envanterini getirir
export const getHouseholdInventory = onCall(async (request) => {

  // 1. Kullanıcının giriş yapmış olduğunu kontrol et
  if (!request.auth) {
    throw new HttpsError(
      "unauthenticated",
      "Envanteri görmek için giriş yapmalısınız."
    );
  }

  const uid = request.auth.uid;

  // 2. Kullanıcının Users belgesini bul
  const userSnapshot = await db
    .collection("Users")
    .doc(uid)
    .get();

  if (!userSnapshot.exists) {
    throw new HttpsError(
      "not-found",
      "Kullanıcı kaydı bulunamadı."
    );
  }

  // 3. Kullanıcının ev ID bilgisini al
  const userData = userSnapshot.data();
  const evId = userData?.evId;

  if (typeof evId !== "string" || !evId.trim()) {
    throw new HttpsError(
      "failed-precondition",
      "Kullanıcının bir eve bağlantısı bulunmuyor."
    );
  }

  // 4. Evin gerçekten mevcut olduğunu kontrol et
  const householdSnapshot = await db
    .collection("Households")
    .doc(evId)
    .get();

  if (!householdSnapshot.exists) {
    throw new HttpsError(
      "not-found",
      "Kullanıcının evi bulunamadı."
    );
  }

  // 5. Kullanıcının bu evin üyesi olduğunu doğrula
  const householdData = householdSnapshot.data();
  const uyeler: unknown = householdData?.uyeler;

  if (!Array.isArray(uyeler) || !uyeler.includes(uid)) {
    throw new HttpsError(
      "permission-denied",
      "Bu evin envanterine erişim yetkiniz yok."
    );
  }

  // 6. Yalnızca bu evin envanterini oku
  const inventorySnapshot = await db
    .collection("Households")
    .doc(evId)
    .collection("Inventory")
    .get();

  // 7. Firestore ürünlerini uygulamaya uygun biçime dönüştür
  const inventory = inventorySnapshot.docs.map((doc) => {
    const data = doc.data();
    const miktar = Number(data.miktar);

    return {
      urunId:
        typeof data.urunId === "string"
          ? data.urunId
          : doc.id,

      urunAdi:
        typeof data.urunAdi === "string"
          ? data.urunAdi
          : "",

      miktar: Number.isFinite(miktar) ? miktar : 0,

      birim:
        typeof data.birim === "string"
          ? data.birim
          : "ADET",

      sonTuketimTarihi:
        typeof data.sonTuketimTarihi === "string"
          ? data.sonTuketimTarihi
          : null,

      konum:
        typeof data.konum === "string"
          ? data.konum
          : "Buzdolabı",

      kritikEsik:
        typeof data.kritikEsik === "number"
          ? data.kritikEsik
          : null,
    };
  });

  return {
    success: true,
    evId,
    count: inventory.length,
    inventory,
  };
});
// Tarif onaylandığında kullanılan malzemeleri stoktan düşer
export const confirmRecipeAndDeduct = onCall(async (request) => {

  // 1. Kullanıcının giriş yaptığını kontrol et
  if (!request.auth) {
    throw new HttpsError(
      "unauthenticated",
      "Giris yapmaniz gerekiyor."
    );
  }

  const uid = request.auth.uid;

  // 2. Gelen verileri kontrol et
  const confirmationId = request.data?.confirmationId;
  const recipeTitle = request.data?.recipeTitle;
  const rawIngredients = request.data?.ingredients;

  if (
    typeof confirmationId !== "string" ||
    !/^[A-Za-z0-9_-]{1,128}$/.test(confirmationId)
  ) {
    throw new HttpsError(
      "invalid-argument",
      "Gecersiz onay kimligi."
    );
  }

  if (
    !Array.isArray(rawIngredients) ||
    rawIngredients.length === 0 ||
    rawIngredients.length > 50
  ) {
    throw new HttpsError(
      "invalid-argument",
      "Tarif malzemeleri gecersiz."
    );
  }

  // 3. Tarif malzemelerini doğrula
  const requestedItems: {
    inventoryId: string;
    quantity: number;
    unit: string;
  }[] = [];

  for (const rawItem of rawIngredients) {
    if (typeof rawItem !== "object" || rawItem === null) {
      throw new HttpsError(
        "invalid-argument",
        "Gecersiz malzeme bilgisi."
      );
    }

    const item = rawItem as Record<string, unknown>;

    const inventoryId =
      typeof item.inventoryId === "string"
        ? item.inventoryId.trim()
        : "";

    const quantity = Number(item.quantity);

    const unit =
      typeof item.unit === "string"
        ? item.unit.trim()
        : "";

    if (
      !inventoryId ||
      !unit ||
      !Number.isFinite(quantity) ||
      quantity <= 0
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Malzeme bilgileri hatali."
      );
    }

    requestedItems.push({
      inventoryId,
      quantity,
      unit,
    });
  }

  // 4. Birim dönüşümü için yardımcı fonksiyonlar
  const normalize = (value: string): string =>
    value
      .toLocaleLowerCase("tr-TR")
      .normalize("NFD")
      .replace(/[\u0300-\u036f]/g, "")
      .replace(/ı/g, "i")
      .trim()
      .replace(/\s+/g, " ");

  const toBaseAmount = (
    quantity: number,
    unit: string
  ): { dimension: string; amount: number } | null => {

    const definitions: Record<
      string,
      { dimension: string; factor: number }
    > = {
      "litre": { dimension: "volume", factor: 1000 },
      "l": { dimension: "volume", factor: 1000 },
      "lt": { dimension: "volume", factor: 1000 },
      "ml": { dimension: "volume", factor: 1 },
      "mililitre": { dimension: "volume", factor: 1 },
      "su bardagi": { dimension: "volume", factor: 200 },
      "cay bardagi": { dimension: "volume", factor: 100 },
      "yemek kasigi": { dimension: "volume", factor: 15 },
      "tatli kasigi": { dimension: "volume", factor: 10 },
      "cay kasigi": { dimension: "volume", factor: 5 },

      "kg": { dimension: "mass", factor: 1000 },
      "kilogram": { dimension: "mass", factor: 1000 },
      "g": { dimension: "mass", factor: 1 },
      "gr": { dimension: "mass", factor: 1 },
      "gram": { dimension: "mass", factor: 1 },

      "adet": { dimension: "count", factor: 1 },
      "tane": { dimension: "count", factor: 1 }
    };

    const definition = definitions[normalize(unit)];

    if (!definition) {
      return null;
    }

    return {
      dimension: definition.dimension,
      amount: quantity * definition.factor
    };
  };

  const convertToStockUnit = (
    quantity: number,
    recipeUnit: string,
    stockUnit: string
  ): number | null => {

    const requested = toBaseAmount(quantity, recipeUnit);
    const stock = toBaseAmount(1, stockUnit);

    if (requested && stock) {
      if (requested.dimension !== stock.dimension) {
        return null;
      }

      return requested.amount / stock.amount;
    }

    if (normalize(recipeUnit) === normalize(stockUnit)) {
      return quantity;
    }

    return null;
  };

  // 5. Bütün stok işlemlerini tek transaction ile gerçekleştir
  return db.runTransaction(async (transaction) => {

    const userRef = db.collection("Users").doc(uid);
    const userSnapshot = await transaction.get(userRef);

    if (!userSnapshot.exists) {
      throw new HttpsError(
        "not-found",
        "Kullanici kaydi bulunamadi."
      );
    }

    const evId = userSnapshot.data()?.evId;

    if (typeof evId !== "string" || !evId.trim()) {
      throw new HttpsError(
        "failed-precondition",
        "Kullanici bir eve bagli degil."
      );
    }

    const householdRef = db.collection("Households").doc(evId);
    const householdSnapshot = await transaction.get(householdRef);

    if (!householdSnapshot.exists) {
      throw new HttpsError(
        "not-found",
        "Ev kaydi bulunamadi."
      );
    }

    const uyeler: unknown = householdSnapshot.data()?.uyeler;

    if (!Array.isArray(uyeler) || !uyeler.includes(uid)) {
      throw new HttpsError(
        "permission-denied",
        "Bu evin envanterine erisim yetkiniz yok."
      );
    }

    // Aynı onay daha önce işlendi mi?
    const confirmationRef = householdRef
      .collection("RecipeConsumptions")
      .doc(confirmationId);

    const previousConfirmation = await transaction.get(confirmationRef);

    if (previousConfirmation.exists) {
      return {
        success: true,
        alreadyProcessed: true,
        evId,
        deducted: previousConfirmation.data()?.deducted ?? []
      };
    }

    // 6. İlgili envanter belgelerini oku
    const inventoryCollection = householdRef.collection("Inventory");

    const uniqueInventoryIds = [
      ...new Set(requestedItems.map((item) => item.inventoryId))
    ];

    const inventorySnapshots = await Promise.all(
      uniqueInventoryIds.map((id) =>
        transaction.get(inventoryCollection.doc(id))
      )
    );

    // 7. Her ürün için düşülecek miktarı hesapla
    const quantitiesToDeduct = new Map<string, number>();

    for (const item of requestedItems) {

      const inventoryItem = inventorySnapshots.find(
        (snapshot) => snapshot.id === item.inventoryId
      );

      if (!inventoryItem || !inventoryItem.exists) {
        throw new HttpsError(
          "failed-precondition",
          "Envanter urunu bulunamadi."
        );
      }

      const data = inventoryItem.data()!;

      const stockUnit =
        typeof data.birim === "string"
          ? data.birim
          : "ADET";

      const stockQuantity = Number(data.miktar);

      if (!Number.isFinite(stockQuantity) || stockQuantity < 0) {
        throw new HttpsError(
          "failed-precondition",
          "Envanter miktari gecersiz."
        );
      }

      const amountToDeduct = convertToStockUnit(
        item.quantity,
        item.unit,
        stockUnit
      );

      if (amountToDeduct === null) {
        throw new HttpsError(
          "failed-precondition",
          "Malzeme birimleri donusturulemiyor."
        );
      }

      const previousAmount =
        quantitiesToDeduct.get(item.inventoryId) ?? 0;

      quantitiesToDeduct.set(
        item.inventoryId,
        previousAmount + amountToDeduct
      );
    }

    // 8. Bütün stokları kontrol et ve güncelle
    const deductedItems: {
      inventoryId: string;
      urunAdi: string;
      dusulenMiktar: number;
      kalanMiktar: number;
      birim: string;
    }[] = [];

    for (const inventoryItem of inventorySnapshots) {

      const amountToDeduct = quantitiesToDeduct.get(
        inventoryItem.id
      );

      if (amountToDeduct === undefined) {
        continue;
      }

      const data = inventoryItem.data()!;
      const currentQuantity = Number(data.miktar);

      if (currentQuantity + 0.000001 < amountToDeduct) {
        throw new HttpsError(
          "failed-precondition",
          `${data.urunAdi} icin yeterli stok bulunmuyor.`
        );
      }

      const remainingQuantity = Math.max(
        0,
        currentQuantity - amountToDeduct
      );

      transaction.update(inventoryItem.ref, {
        miktar: remainingQuantity
      });

      deductedItems.push({
        inventoryId: inventoryItem.id,
        urunAdi: data.urunAdi ?? "",
        dusulenMiktar: amountToDeduct,
        kalanMiktar: remainingQuantity,
        birim: data.birim ?? "ADET"
      });
    }

    // 9. İşlem kaydı oluştur
    transaction.create(confirmationRef, {
      uid,
      recipeTitle:
        typeof recipeTitle === "string"
          ? recipeTitle
          : "Tarif",
      deducted: deductedItems,
      confirmedAt: new Date().toISOString()
    });

    return {
      success: true,
      alreadyProcessed: false,
      evId,
      deducted: deductedItems
    };
  });
});