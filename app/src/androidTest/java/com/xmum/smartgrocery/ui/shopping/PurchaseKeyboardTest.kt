package com.xmum.smartgrocery.ui.shopping

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.xmum.smartgrocery.R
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

/** Taps the visible Compose field and verifies an actual software keyboard, then saves the price. */
class PurchaseKeyboardTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation get() = instrumentation.uiAutomation
    private val db get() = (instrumentation as VoiceCommandTestRunner).database

    @Test fun purchasePriceOpensDecimalKeyboardAndSavesEnteredTotalOnce(): Unit = runBlocking {
        db.clearAllTables(); db.useTestAccount("purchase-keyboard")
        db.shoppingListDao().insertManual(ShoppingListItem(itemName = "Water", category = "Beverages",
            quantityNeeded = 2, quantityLabel = "2 bottles", estimatedUnitPrice = 0.0,
            addedBy = "Manual", assignedTo = "Me"))
        val item = db.shoppingListDao().getShoppingListItems().first().single()
        val oldFlags = automation.serviceInfo.flags
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            scenario.onActivity { activity ->
                activity.openPantryAction(PantryAction.Shopping)
                activity.supportFragmentManager.executePendingTransactions()
                val fragment = activity.supportFragmentManager.findFragmentById(R.id.fragment_container) as ShoppingListFragment
                ShoppingListFragment::class.java.getDeclaredMethod("showPurchasePriceDialog", ShoppingListItem::class.java)
                    .apply { isAccessible = true }.invoke(fragment, item)
            }
            eventually { find { it.className == "android.widget.EditText" } != null }
            val field = find { it.className == "android.widget.EditText" }!!
            val rect = Rect().also(field::getBoundsInScreen)
            val time = SystemClock.uptimeMillis()
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, rect.centerX().toFloat(), rect.centerY().toFloat(), 0).also {
                    it.source = InputDevice.SOURCE_TOUCHSCREEN
                    instrumentation.sendPointerSync(it); it.recycle()
                }
            }
            eventually { automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } }
            instrumentation.waitForIdleSync()
            File(instrumentation.targetContext.getExternalFilesDir(null), "purchase-keyboard.png").outputStream().use { out ->
                automation.takeScreenshot()?.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val edit = find { it.className == "android.widget.EditText" }!!
            assertTrue(edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "12.50")
            }))
            eventually { find { it.className == "android.widget.EditText" && it.text?.toString() == "12.50" } != null }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            eventually { !automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } }
            eventually {
                find { it.text?.toString() == "Confirm purchase" && clickableParent(it) != null }
                    ?.let { clickableParent(it)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) } == true
            }
            eventually { runBlocking { db.groceryDao().getPurchaseHistory().first().size == 1 } }
            assertTrue(db.shoppingListDao().getShoppingListItems().first().isEmpty())
            val saved = db.groceryDao().getAllItemsOnce().single()
            assertEquals(2, saved.quantity); assertEquals("bottles", saved.unit)
            assertEquals(12.5, saved.quantity * saved.price, 0.000001)
            val purchase = db.groceryDao().getPurchaseHistory().first().single()
            assertEquals(12.5, purchase.amountChanged * purchase.unitPriceAtChange, 0.000001)
        } finally {
            scenario.close()
            automation.serviceInfo = automation.serviceInfo.apply { flags = oldFlags }
        }
    }

    private fun clickableParent(start: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var node: AccessibilityNodeInfo? = start
        while (node != null && !node.isClickable) node = node.parent
        return node
    }
    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (predicate(node)) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let { search(it)?.let { found -> return found } }
            return null
        }
        return automation.rootInActiveWindow?.let(::search)
    }
    private fun eventually(condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15000
        while (SystemClock.uptimeMillis() < deadline) { if (condition()) return; SystemClock.sleep(100) }
        assertTrue("Purchase dialog did not reach expected state", condition())
    }
}
