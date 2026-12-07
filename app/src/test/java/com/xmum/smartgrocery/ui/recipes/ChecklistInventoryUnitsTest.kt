package com.xmum.smartgrocery.ui.recipes

import com.google.gson.Gson
import com.xmum.smartgrocery.data.local.entity.GroceryItem
import com.xmum.smartgrocery.data.network.AiApiService
import com.xmum.smartgrocery.data.network.dto.RecipeRequest
import com.xmum.smartgrocery.data.network.dto.RecipeResponse
import com.xmum.smartgrocery.data.repository.RecipeRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ChecklistInventoryUnitsTest {
    @Test fun checklistRequestPreservesSavedMassVolumeCountAndContainerUnits() = runBlocking {
        var captured: RecipeRequest? = null
        val repository = RecipeRepository(object : AiApiService {
            override suspend fun generateRecipes(request: RecipeRequest): RecipeResponse {
                captured = request
                return RecipeResponse(dishName = "Beef noodle", servings = 2)
            }
        })
        val inventory = listOf(
            GroceryItem(id = 1, name = "Wheat Noodles", quantity = 200, unit = "g", price = 0.0, category = "Pantry"),
            GroceryItem(id = 2, name = "Milk", quantity = 800, unit = "ml", price = 0.0, category = "Dairy"),
            GroceryItem(id = 3, name = "Eggs", quantity = 12, unit = "pcs", price = 0.0, category = "Dairy"),
            GroceryItem(id = 4, name = "Garlic", quantity = 3, unit = "cloves", price = 0.0, category = "Produce"),
            GroceryItem(id = 5, name = "Instant Noodles", quantity = 2, unit = "packs", price = 0.0, category = "Pantry")
        )
        repository.generateChecklistAssistantResult(inventory, "beef noodle for 2 ppl")
        val request = requireNotNull(captured)
        val sent = request.availableIngredients.associateBy { it.itemId }
        assertEquals(inventory.size, sent.size)
        inventory.forEach {
            assertEquals(it.unit, sent.getValue(it.id).unit)
            assertEquals(it.quantity.toDouble(), sent.getValue(it.id).quantity, 0.0)
        }
        val wire = Gson().toJsonTree(request).asJsonObject.getAsJsonArray("available_ingredients")
        val noodles = wire.first { it.asJsonObject["item_id"].asInt == 1 }.asJsonObject
        assertEquals("g", noodles["unit"].asString)
        assertEquals(200, noodles["quantity"].asInt)
        assertEquals("beef noodle for 2 ppl", request.userPrompt)
    }
}
