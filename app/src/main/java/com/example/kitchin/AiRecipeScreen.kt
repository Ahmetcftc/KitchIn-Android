
package com.example.kitchin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun AiRecipeScreen(
    repo: KitchenRepository,
    onStatus: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedMode by remember {
        mutableStateOf(RecipeMode.IN_STOCK)
    }

    var servings by remember { mutableIntStateOf(2) }

    var recipes by remember {
        mutableStateOf<List<Recipe>>(emptyList())
    }

    var loading by remember { mutableStateOf(false) }

    var busyRecipeId by remember {
        mutableStateOf<String?>(null)
    }

    val confirmedRecipeIds = remember {
        mutableStateListOf<String>()
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {

        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Yapay Zeka Tarif Asistanı",
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color(0xFF214E3B),
                    fontWeight = FontWeight.Bold
                )

                Text("Evdeki malzemelere göre tarifini seç.", color = Color(0xFF65766C))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = selectedMode == RecipeMode.IN_STOCK,
                        onClick = {
                            selectedMode = RecipeMode.IN_STOCK
                            recipes = emptyList()
                        },
                        label = { Text("Evdekiler") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFFEAF2EB), selectedLabelColor = Color(0xFF214E3B))
                    )

                    FilterChip(
                        selected = selectedMode == RecipeMode.MISSING_ITEMS,
                        onClick = {
                            selectedMode = RecipeMode.MISSING_ITEMS
                            recipes = emptyList()
                        },
                        label = { Text("Eksik ürünler") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFFEAF2EB), selectedLabelColor = Color(0xFF214E3B))
                    )
                }

                FilterChip(
                    selected = selectedMode == RecipeMode.EXPIRING_SOON,
                    onClick = {
                        selectedMode = RecipeMode.EXPIRING_SOON
                        recipes = emptyList()
                    },
                    label = { Text("Tarihi yaklaşanlar") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFFEAF2EB), selectedLabelColor = Color(0xFF214E3B))
                )

                HorizontalDivider()

                Text("Kaç kişilik tarif istiyorsun?")

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            if (servings > 1) servings--
                        },
                        enabled = servings > 1
                    ) {
                        Text("-")
                    }

                    Text(
                        text = "$servings kişi",
                        style = MaterialTheme.typography.titleMedium
                    )

                    OutlinedButton(
                        onClick = {
                            if (servings < 12) servings++
                        },
                        enabled = servings < 12
                    ) {
                        Text("+")
                    }
                }

                Button(
                    onClick = {
                        loading = true
                        recipes = emptyList()

                        repo.tarifleriGetir(
                            mode = selectedMode,
                            servings = servings
                        ) { success, result, error ->

                            loading = false

                            if (success) {
                                recipes = result
                                onStatus("${result.size} tarif oluşturuldu.")
                            } else {
                                onStatus(error ?: "Tarif oluşturulamadı.")
                            }
                        }
                    },
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (loading) "Tarifler hazırlanıyor..."
                        else "Bana Tarif Öner"
                    )
                }

                if (loading) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (recipes.isEmpty() && !loading) {
                    Text(
                        text = "Seçtiğin moda göre tarif önerilerini burada görebilirsin.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF65766C)
                    )
                }
            }
        }

        items(
            items = recipes,
            key = { it.confirmationId }
        ) { recipe ->

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {

                    Text(
                        text = recipe.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color(0xFF214E3B),
                        fontWeight = FontWeight.Bold
                    )

                    Text(recipe.description)

                    Text(
                        "${recipe.preparationTimeMinutes} dakika • ${recipe.servings} kişilik",
                        style = MaterialTheme.typography.bodySmall
                    )

                    HorizontalDivider()

                    Text(
                        "Malzemeler",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFF214E3B),
                        fontWeight = FontWeight.SemiBold
                    )

                    recipe.ingredients.forEach { ingredient ->

                        val available =
                            ingredient.fromInventory &&
                                    !ingredient.inventoryId.isNullOrBlank()

                        Text(
                            text = "${if (available) "✓" else "＋"} " +
                                    "${ingredient.name}: " +
                                    "${ingredient.quantity} ${ingredient.unit}" +
                                    if (available) " (Stokta)" else " (Eksik)"
                        )
                    }

                    if (recipe.missingItems.isNotEmpty()) {
                        Text(
                            "Eksik ürünler: ${recipe.missingItems.joinToString(", ")}",
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    HorizontalDivider()

                    Text(
                        "Hazırlanışı",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFF214E3B),
                        fontWeight = FontWeight.SemiBold
                    )

                    recipe.steps.forEachIndexed { index, step ->
                        Text("${index + 1}. $step")
                    }

                    val canConfirm =
                        recipe.ingredients.any { it.fromInventory } &&
                                recipe.ingredients
                                    .filter { it.fromInventory }
                                    .all { !it.inventoryId.isNullOrBlank() }

                    val isConfirmed =
                        recipe.confirmationId in confirmedRecipeIds

                    Button(
                        onClick = {

                            busyRecipeId = recipe.confirmationId

                            repo.tarifiOnaylaVeStoktanDus(
                                confirmationId = recipe.confirmationId,
                                recipeIngredients = recipe.ingredients
                            ) { success, message ->

                                busyRecipeId = null

                                if (success) {
                                    if (recipe.confirmationId !in confirmedRecipeIds) {
                                        confirmedRecipeIds.add(recipe.confirmationId)
                                    }
                                }

                                onStatus(
                                    if (success) message ?: "Tarif onaylandı."
                                    else "Hata: ${message ?: "İşlem başarısız."}"
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF214E3B)),
                        enabled = canConfirm &&
                                !isConfirmed &&
                                busyRecipeId == null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            when {
                                isConfirmed -> "Tarif Onaylandı"
                                busyRecipeId == recipe.confirmationId -> "İşleniyor..."
                                else -> "Yemeği Yaptım ✓"
                            }
                        )
                    }
                }
            }
        }
    }
}


