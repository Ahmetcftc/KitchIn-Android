
import { setGlobalOptions } from "firebase-functions";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { defineSecret } from "firebase-functions/params";
import { GoogleGenAI } from "@google/genai";

setGlobalOptions({ maxInstances: 10 });

const geminiApiKey = defineSecret("GEMINI_API_KEY");

type RecipeMode =
  | "in_stock"
  | "missing_items"
  | "expiring_soon";

interface Ingredient {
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
    const apiKey = geminiApiKey.value();

    if (!apiKey) {
      throw new HttpsError(
        "failed-precondition",
        "Gemini API anahtarı bulunamadı."
      );
    }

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

    const rawIngredients: unknown = request.data?.ingredients;

    if (
      !Array.isArray(rawIngredients) ||
      rawIngredients.length === 0 ||
      rawIngredients.length > 30
    ) {
      throw new HttpsError(
        "invalid-argument",
        "1 ile 30 arasında malzeme göndermelisiniz."
      );
    }

    const ingredients: Ingredient[] = rawIngredients.map(
      (item: unknown) => {
        if (typeof item !== "object" || item === null) {
          throw new HttpsError(
            "invalid-argument",
            "Geçersiz malzeme."
          );
        }

        const product = item as Record<string, unknown>;

        const name =
          typeof product.name === "string"
            ? product.name.trim()
            : "";

        const quantity = Number(product.quantity);

        const unit =
          typeof product.unit === "string"
            ? product.unit.trim()
            : "";

        const expirationDate =
          typeof product.expirationDate === "string"
            ? product.expirationDate.trim()
            : undefined;

        if (
          !name ||
          !unit ||
          !Number.isFinite(quantity) ||
          quantity <= 0
        ) {
          throw new HttpsError(
            "invalid-argument",
            "Malzeme bilgileri hatalı."
          );
        }

        return {
          name,
          quantity,
          unit,
          ...(expirationDate ? { expirationDate } : {}),
        };
      }
    );

    if (
      mode === "expiring_soon" &&
      !ingredients.some((item) => item.expirationDate)
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Bu mod için son kullanma tarihi bulunan ürün gerekli."
      );
    }

   
const dateParts = new Intl.DateTimeFormat("en-US", {
  timeZone: "Europe/Istanbul",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
}).formatToParts(new Date());

const datePart = (type: string) =>
  dateParts.find((part) => part.type === type)?.value ?? "";

const today =
  `${datePart("year")}-${datePart("month")}-${datePart("day")}`;

const sevenDaysLaterDate = new Date(
  `${today}T00:00:00.000Z`
);
sevenDaysLaterDate.setUTCDate(
  sevenDaysLaterDate.getUTCDate() + 7
);

const sevenDaysLater =
  sevenDaysLaterDate.toISOString().slice(0, 10);

// Önümüzdeki 7 gün içinde tarihi yaklaşan ürünler
const nearExpiryIngredients = ingredients
  .filter((item) =>
    item.expirationDate !== undefined &&
    item.expirationDate >= today &&
    item.expirationDate <= sevenDaysLater
  )
  .sort((a, b) =>
    (a.expirationDate ?? "").localeCompare(
      b.expirationDate ?? ""
    )
  );

// Tarihi geçmiş ürünleri kullanılabilir envanterden çıkar
const usableIngredients = ingredients.filter(
  (item) =>
    !item.expirationDate ||
    item.expirationDate >= today
);

// Bu mod için yaklaşan tarihli ürün bulunmalı
if (
  mode === "expiring_soon" &&
  nearExpiryIngredients.length === 0
) {
  throw new HttpsError(
    "failed-precondition",
    "Önümüzdeki 7 gün içinde son kullanma tarihi yaklaşan ürün bulunamadı."
  );
}

const ingredientsForPrompt =
  mode === "expiring_soon"
    ? usableIngredients
    : ingredients;

const ingredientList = ingredientsForPrompt
  .map((item) =>
    `- ${item.name}: ${item.quantity} ${item.unit}` +
    (item.expirationDate
      ? `, son kullanma tarihi: ${item.expirationDate}`
      : "")
  )
  .join("\n");

const nearExpiryList = nearExpiryIngredients
  .map((item) =>
    `- ${item.name}: ${item.quantity} ${item.unit}, son kullanma tarihi: ${item.expirationDate}`
  )
  .join("\n");

    const modeInstructions: Record<RecipeMode, string> = {
      in_stock: `
        YALNIZCA verilen envanter ürünlerini kullan.
        Envanterde bulunmayan hiçbir malzemeyi ekleme.
        Tüm malzemelerin fromInventory değeri true olsun.
        missingItems boş dizi olsun.
      `,

      missing_items: `
        Verilen envanter ürünlerini öncelikli kullan.
        Her tarifte en fazla 3 ek malzeme önerebilirsin.
        Envanterde bulunan ürünlerin fromInventory değeri true,
        bulunmayanların false olsun.
        missingItems alanında eksik ürünleri listele.
      `,

      expiring_soon: `
       Bugünün tarihi: ${today}.

       Her tarifte son 7 gün içinde tarihi yaklaşan
       ürünlerden en az birini kullan.

       Bu ürünleri değerlendirmeye öncelik ver.

       Tarihi geçmiş ürünleri kesinlikle kullanma.

       Her tarif için envanterdeki ve eksik
       malzemeleri doğru ayırt et.
      `,
    };

    try {
      const ai = new GoogleGenAI({ apiKey });

      const response = await ai.models.generateContent({
        model: "gemini-3.5-flash-lite",

        contents: `
          Sen Kitch In adlı mutfak uygulamasının
          yemek asistanısın.

          Kullanıcının mutfak envanteri:

          ${ingredientList}

          ÇALIŞMA MODU:

          SON 7 GÜNDE TARİHİ YAKLAŞAN ÜRÜNLER:

          ${nearExpiryList}

          ${modeInstructions[mode]}

          Tam olarak 3 farklı yemek tarifi öner.

          Her tarif için:
          - Yemek adı
          - Kısa açıklama
          - Hazırlanma süresi
          - Porsiyon sayısı
          - Malzemeler ve miktarları
          - Eksik malzemeler
          - Hazırlanış adımları

          Cevabı sadece geçerli JSON olarak döndür.
          Markdown kullanma.
          Türkçe cevap ver.

          JSON yapısı:

          {
            "recipes": [
              {
                "title": "Yemek adı",
                "description": "Kısa açıklama",
                "preparationTimeMinutes": 20,
                "servings": 2,
                "ingredients": [
                  {
                    "name": "Patates",
                    "quantity": 2,
                    "unit": "adet",
                    "fromInventory": true
                  }
                ],
                "missingItems": [],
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
          maxOutputTokens: 2500,
          responseMimeType: "application/json",
        },
      });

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
        throw new Error("Gemini geçersiz tarif formatı döndürdü.");
      }

      const recipes = (
        result as { recipes: unknown[] }
      ).recipes;

      return {
        success: true,
        model: "gemini-3.5-flash-lite",
        mode,
        recipes,
      };

    } catch (error) {
      console.error("Tarif üretme hatası:", error);

      throw new HttpsError(
        "internal",
        "Tarifler oluşturulamadı."
      );
    }
  }
);
