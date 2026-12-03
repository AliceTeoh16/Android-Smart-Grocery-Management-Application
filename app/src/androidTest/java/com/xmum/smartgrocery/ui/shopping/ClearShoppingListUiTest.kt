package com.xmum.smartgrocery.ui.shopping

import android.os.SystemClock
import android.graphics.Rect
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.xmum.smartgrocery.R
import com.xmum.smartgrocery.data.local.entity.ShoppingListItem
import com.xmum.smartgrocery.data.local.useTestAccount
import com.xmum.smartgrocery.data.session.SessionManager
import com.xmum.smartgrocery.ui.main.MainActivity
import com.xmum.smartgrocery.ui.main.VoiceCommandTestRunner
import com.xmum.smartgrocery.ui.pantrypal.PantryAction
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class ClearShoppingListUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val db get() = (instrumentation as VoiceCommandTestRunner).database
    private val manager get() = SessionManager(db)

    private suspend fun seed() {
        db.clearAllTables(); db.useTestAccount("clear-ui")
        repeat(2) { db.shoppingListDao().insertManual(item("Private $it", "Me")) }
        manager.createHousehold("Clear UI family")
        repeat(2) { db.shoppingListDao().insertManual(item("Shared $it", "Household")) }
        manager.selectHousehold(null)
    }

    @Test fun clearListRequiresConfirmationClearsSelectedScopeAndDisablesWhenEmpty(): Unit = runBlocking {
        seed()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            scenario.onActivity {
                it.openPantryAction(PantryAction.Shopping)
                it.supportFragmentManager.executePendingTransactions()
            }
            visit("Private 1")
            click("Clear list")
            visit("Clear personal shopping list?")
            click("Cancel")
            assertEquals(2, db.shoppingListDao().getShoppingListItems().first().size)
            click("Clear list"); click("Clear all items")
            eventually { runBlocking { db.shoppingListDao().getShoppingListItems().first().isEmpty() } }
            visit("Your list is clear")
            reveal("Clear list")
            eventually { find("Clear list")?.let { !it.isEnabled || button(it)?.isEnabled == false } == true }
            click("Household")
            visit("Shared 0")
            assertEquals(2, db.shoppingListDao().getShoppingListItems().first().size)
            click("Clear list"); visit("Clear household shopping list?")
            visit("Remove all items from this household shopping list? This clears the shared list for all household members.")
            capture("clear-household-confirmation")
            click("Clear all items")
            eventually { runBlocking { db.shoppingListDao().getShoppingListItems().first().isEmpty() } }
            visit("Your list is clear")
        } finally { scenario.close() }
    }

    @Test fun changingScopeWhileConfirmationIsOpenDoesNotDeleteEitherList(): Unit = runBlocking {
        seed()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            lateinit var model: ShoppingListViewModel
            scenario.onActivity {
                it.openPantryAction(PantryAction.Shopping)
                it.supportFragmentManager.executePendingTransactions()
                model = ViewModelProvider(it.supportFragmentManager.findFragmentById(R.id.fragment_container)!!)[ShoppingListViewModel::class.java]
            }
            visit("Private 1")
            click("Clear list"); visit("Clear personal shopping list?")
            manager.selectScope(true)
            val message = async(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                withTimeout(15000) { model.messages.first() }
            }
            click("Clear all items")
            assertTrue(message.await().contains("Shopping list changed"))
            assertEquals(2, db.shoppingListDao().getShoppingListItems().first().size)
            manager.selectHousehold(null)
            assertEquals(2, db.shoppingListDao().getShoppingListItems().first().size)
        } finally { scenario.close() }
    }

    private fun item(name: String, target: String) = ShoppingListItem(itemName = name,
        category = "Dairy", quantityNeeded = 1, estimatedUnitPrice = 2.0, assignedTo = target)
    private fun find(text: String): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isVisibleToUser && node.text?.toString() == text) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let { search(it)?.let { found -> return found } }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::search)
    }
    private fun button(start: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var node: AccessibilityNodeInfo? = start
        while (node != null && !node.isClickable) node = node.parent
        return node
    }
    private fun visit(text: String) {
        reveal(text)
        eventually { find(text) != null }
    }
    private fun click(text: String) {
        reveal(text)
        if (text == "Clear list") {
            // Verify real finger taps on the bottom action, including any overlapping footer.
            var bounds = Rect()
            eventually {
                find(text)?.let { node ->
                    node.getBoundsInScreen(bounds)
                    button(node)?.isEnabled == true && !bounds.isEmpty
                } == true
            }
            val time = SystemClock.uptimeMillis()
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                MotionEvent.obtain(time, SystemClock.uptimeMillis(), action,
                    bounds.centerX().toFloat(), bounds.centerY().toFloat(), 0).also {
                    it.source = InputDevice.SOURCE_TOUCHSCREEN
                    instrumentation.sendPointerSync(it); it.recycle()
                }
            }
            instrumentation.waitForIdleSync()
            return
        }
        eventually { find(text)?.let { button(it)?.takeIf { view -> view.isEnabled }
            ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) } == true }
        instrumentation.waitForIdleSync()
    }
    private fun reveal(text: String) {
        for (direction in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
            repeat(8) {
                if (find(text) != null) return
                val scrolls = mutableListOf<AccessibilityNodeInfo>()
                fun collect(node: AccessibilityNodeInfo) {
                    if (node.isScrollable) scrolls.add(node)
                    for (i in 0 until node.childCount) node.getChild(i)?.let(::collect)
                }
                instrumentation.uiAutomation.rootInActiveWindow?.let(::collect)
                // Scroll the page around the embedded RecyclerView, rather than scrolling only its rows.
                val page = scrolls.maxByOrNull { node ->
                    val bounds = Rect().also(node::getBoundsInScreen)
                    bounds.width().toLong() * bounds.height()
                } ?: return
                page.performAction(direction)
                instrumentation.waitForIdleSync(); SystemClock.sleep(300)
            }
        }
    }
    private fun eventually(condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15000
        while (SystemClock.uptimeMillis() < deadline) { if (condition()) return; SystemClock.sleep(100) }
        assertTrue("Shopping list did not reach expected state", condition())
    }
    private fun capture(name: String) {
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
