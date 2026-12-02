package com.xmum.smartgrocery.utils;

import androidx.annotation.Nullable;

/** Recognizes explicit units saved by the manual form, without reinterpreting AI/voice quantities. */
public final class ManualShoppingUnits {
    private ManualShoppingUnits() { }

    @Nullable
    public static String stockUnit(String addedBy, int quantity, String quantityLabel) {
        if (!"Manual".equals(addedBy) || quantity <= 0) return null;
        for (String unit : InventoryUnits.OPTIONS) {
            if (unit.equals(InventoryUnits.stockUnit(unit))
                    && (quantity + " " + unit).equals(quantityLabel)) return unit;
        }
        return null;
    }
}
