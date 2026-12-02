package com.xmum.smartgrocery.utils

import org.junit.Assert.*
import org.junit.Test

class ManualShoppingUnitsTest {
    @Test fun everyFormOptionRoundTripsThroughCanonicalStockUnits() {
        InventoryUnits.OPTIONS.forEach { selected ->
            val count = InventoryUnits.stockQuantity("2", selected, false)
            val stockUnit = InventoryUnits.stockUnit(selected)
            assertEquals(stockUnit, ManualShoppingUnits.stockUnit("Manual", count, "$count $stockUnit"))
        }
    }

    @Test fun legacyAiAndVoiceQuantitiesAreNotReinterpreted() {
        listOf("AI", "Voice", "Auto", "Checklist", "Recipe").forEach {
            assertNull(ManualShoppingUnits.stockUnit(it, 500, "500 g"))
        }
        assertNull(ManualShoppingUnits.stockUnit("Manual", 3, ""))
        assertNull(ManualShoppingUnits.stockUnit("Manual", 3, "1 pack"))
        assertNull(ManualShoppingUnits.stockUnit("Manual", 3, "3 unsupported"))
    }
}
