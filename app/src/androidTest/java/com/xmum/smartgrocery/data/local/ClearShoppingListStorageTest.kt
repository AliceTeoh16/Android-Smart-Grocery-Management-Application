package com.xmum.smartgrocery.data.local

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.xmum.smartgrocery.data.local.dao.DataScope
import com.xmum.smartgrocery.data.local.dao.setBudget
import com.xmum.smartgrocery.data.local.entity.*
import com.xmum.smartgrocery.data.session.SessionManager
import com.xmum.smartgrocery.data.sharing.CloudHousehold
import com.xmum.smartgrocery.data.sharing.SharingSchema
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Bulk deletion uses isolated Room storage and the production household deletion triggers. */
class ClearShoppingListStorageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private suspend fun seed(db: AppDatabase): String {
        db.useTestAccount("clear-alice")
        val manager = SessionManager(db)
        repeat(2) { db.shoppingListDao().insertManual(item("Alice private $it", "Me", it == 1)) }
        db.groceryDao().insertWithLog(GroceryItem(name = "Private stock", quantity = 2, price = 3.0, category = "Dairy"))
        db.budgetDao().setBudget(BudgetEntry("2026-12", 100.0))
        val home = manager.createHousehold("Clear family")
        SharingSchema.install(db.openHelper.writableDatabase)
        db.sharingDao().household(CloudHousehold(home.householdId, "http://127.0.0.1:8791/", "clear-home"))
        repeat(2) { db.shoppingListDao().insertManual(item("Shared Alice $it", "Household", it == 1)) }
        db.groceryDao().insertWithLog(GroceryItem(name = "Shared stock", quantity = 3, price = 4.0, category = "Dairy"))
        db.budgetDao().setBudget(BudgetEntry("2026-12", 200.0))
        val other = manager.createHousehold("Other family")
        db.shoppingListDao().insertManual(item("Other household", "Household"))
        db.useTestAccount("clear-ben")
        db.shoppingListDao().insertManual(item("Ben private", "Me"))
        manager.joinHousehold(home.joinCode)
        db.shoppingListDao().insertManual(item("Shared Ben", "Household"))
        db.accountDao().setSession(LocalSessionEntity(userId = "clear-alice", householdId = home.householdId))
        assertNotEquals(home.householdId, other.householdId)
        return home.householdId
    }

    @Test fun personalClearRemovesCheckedAndUncheckedWithoutTouchingOtherScopesOrPurchases(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            seed(db)
            val before = preserved(db)
            SessionManager(db).selectHousehold(null)
            db.shoppingListDao().clearAll(DataScope("clear-alice", null))
            assertTrue(db.shoppingListDao().getShoppingListItems().first().isEmpty())
            assertEquals(5, rows(db, "shopping_list_items").size)
            assertEquals(before, preserved(db))
            assertTrue(db.sharingDao().pending().first().none { it.type == "shopping" && it.deleted })
        } finally { db.close() }
    }

    @Test fun householdClearIncludesAllMembersAndQueuesEachDeletionForOfflineSync(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val household = seed(db)
            val before = preserved(db)
            val items = db.shoppingListDao().getShoppingListItems().first()
            assertEquals(setOf("clear-alice", "clear-ben"), items.map { it.userId }.toSet())
            db.shoppingListDao().clearAll(DataScope("clear-alice", household))
            assertTrue(db.shoppingListDao().getShoppingListItems().first().isEmpty())
            assertEquals(4, rows(db, "shopping_list_items").size)
            val deletions = db.sharingDao().pending().first().filter { it.type == "shopping" && it.deleted }
            assertEquals(items.map { it.id.toString() }.toSet(), deletions.map { it.localKey }.toSet())
            assertTrue(deletions.all { it.householdId == household })
            assertEquals(before, preserved(db))
        } finally { db.close() }
    }

    @Test fun staleScopeAndAccountSwitchCannotClearAnotherList(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val household = seed(db)
            val before = rows(db, "shopping_list_items")
            SessionManager(db).selectHousehold(null)
            assertTrue(runCatching { db.shoppingListDao().clearAll(DataScope("clear-alice", household)) }.isFailure)
            db.useTestAccount("clear-ben")
            assertTrue(runCatching { db.shoppingListDao().clearAll(DataScope("clear-alice", null)) }.isFailure)
            assertEquals(before, rows(db, "shopping_list_items"))
        } finally { db.close() }
    }

    private fun item(name: String, target: String, checked: Boolean = false) = ShoppingListItem(
        itemName = name, category = "Dairy", quantityNeeded = 2, estimatedUnitPrice = 3.0,
        assignedTo = target, isChecked = checked, addedBy = "Manual")
    private fun preserved(db: AppDatabase) = listOf("grocery_items", "inventory_logs", "budget_entries").associateWith { rows(db, it) }
    private fun rows(db: AppDatabase, table: String): List<List<String?>> =
        db.openHelper.readableDatabase.query("SELECT * FROM $table ORDER BY rowid").use { cursor ->
            buildList { while (cursor.moveToNext()) add((0 until cursor.columnCount).map { cursor.getString(it) }) }
        }
}
