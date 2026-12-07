package com.xmum.smartgrocery.ui.shopping

import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.xmum.smartgrocery.data.local.entity.ShoppingListItem
import com.xmum.smartgrocery.data.local.useTestAccount
import com.xmum.smartgrocery.ui.main.MainActivity
import com.xmum.smartgrocery.ui.main.VoiceCommandTestRunner
import com.xmum.smartgrocery.ui.pantrypal.PantryAction
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Exercises the visible edit action, cancel behaviour and actual-price checkout against RAM storage. */
class ShoppingEstimateUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val db get() = (instrumentation as VoiceCommandTestRunner).database

    @Test fun editedEstimateSurvivesReopenAndOnlyTheConfirmedActualPriceBecomesSpending(): Unit = runBlocking {
        db.clearAllTables(); db.useTestAccount("estimate-ui")
        db.shoppingListDao().insertManual(ShoppingListItem(itemName = "Milk", category = "Dairy", quantityNeeded = 3,
            quantityLabel = "3 bottles", estimatedUnitPrice = 2.0, addedBy = "Manual", assignedTo = "Me"))
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            scenario.onActivity { it.openPantryAction(PantryAction.Shopping) }
            click("Edit estimated price for Milk")
            eventually { findText("Estimated total price (RM)") != null }
            enterPrice("12.00")
            capture("shopping-edit-estimate")
            click("Save estimate")
            eventually { findText("RM 12.00 est.") != null && findText("RM 12.00") != null }
            capture("shopping-estimate-saved")
            assertEquals(4.0, db.shoppingListDao().getShoppingListItems().first().single().estimatedUnitPrice, 0.000001)
            assertTrue(db.groceryDao().getPurchaseHistory().first().isEmpty())
            scenario.recreate()
            eventually { findText("RM 12.00 est.") != null }
            click("Mark purchased")
            eventually { findText("Actual total paid (RM)") != null }
            assertTrue(db.groceryDao().getPurchaseHistory().first().isEmpty())
            assertEquals(1, db.shoppingListDao().getShoppingListItems().first().size)
            click("Cancel")
            eventually { findText("RM 12.00 est.") != null }
            click("Mark purchased")
            eventually { findText("Actual total paid (RM)") != null }
            enterPrice("15.00")
            capture("shopping-actual-price")
            click("Confirm purchase")
            eventually { runBlocking { db.groceryDao().getPurchaseHistory().first().size == 1 } }
            val purchase = db.groceryDao().getPurchaseHistory().first().single()
            assertEquals(15.0, purchase.amountChanged * purchase.unitPriceAtChange, 0.000001)
            assertEquals(15.0, db.groceryDao().getAllItemsOnce().single().let { it.quantity * it.price }, 0.000001)
            assertTrue(db.shoppingListDao().getShoppingListItems().first().isEmpty())
        } finally { scenario.close() }
    }

    private fun enterPrice(value: String) {
        eventually { find { it.className == "android.widget.EditText" } != null }
        assertTrue(find { it.className == "android.widget.EditText" }!!.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }))
        eventually { find { it.className == "android.widget.EditText" && it.text?.toString() == value } != null }
    }
    private fun click(label: String) {
        eventually {
            find { (it.text?.toString() == label || it.contentDescription?.toString() == label) && clickableParent(it) != null }
                ?.let { clickableParent(it)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) } == true
        }
        instrumentation.waitForIdleSync()
    }
    private fun clickableParent(start: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var node: AccessibilityNodeInfo? = start
        while (node != null && !node.isClickable) node = node.parent
        return node
    }
    private fun findText(value: String) = find { it.text?.toString() == value || it.contentDescription?.toString() == value }
    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (predicate(node)) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let { search(it)?.let { found -> return found } }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::search)
    }
    private fun capture(name: String) {
        File(instrumentation.targetContext.getExternalFilesDir(null), "$name.png").outputStream().use {
            instrumentation.uiAutomation.takeScreenshot()?.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
    private fun eventually(condition: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 15000
        while (SystemClock.uptimeMillis() < until) { if (condition()) return; SystemClock.sleep(100) }
        assertTrue("Shopping estimate flow did not reach expected state", condition())
    }
}
