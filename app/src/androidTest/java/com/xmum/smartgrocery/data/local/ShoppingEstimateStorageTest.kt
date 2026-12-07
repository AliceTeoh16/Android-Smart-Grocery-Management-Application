package com.xmum.smartgrocery.data.local

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.xmum.smartgrocery.data.local.entity.ShoppingListItem
import com.xmum.smartgrocery.data.session.SessionManager
import com.xmum.smartgrocery.data.sharing.CloudHousehold
import com.xmum.smartgrocery.data.sharing.SharingSchema
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ShoppingEstimateStorageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun draft(target: String = "Me") = ShoppingListItem(itemName = "Milk", category = "Dairy",
        quantityNeeded = 3, quantityLabel = "3 bottles", estimatedUnitPrice = 2.0, addedBy = "Manual", assignedTo = target)

    @Test fun estimateChangesOnlyThePlannedTotalAndAllowsZeroWithoutRecordingAPurchase(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            db.useTestAccount("estimate-alice")
            val id = db.shoppingListDao().insertManual(draft()).toInt()
            val original = db.shoppingListDao().getById(id)!!
            db.shoppingListDao().updateEstimatedTotal(original, 12.0)
            val updated = db.shoppingListDao().getById(id)!!
            assertEquals(4.0, updated.estimatedUnitPrice, 0.000001)
            assertEquals(3, updated.quantityNeeded); assertEquals("3 bottles", updated.quantityLabel)
            assertFalse(updated.isChecked)
            db.shoppingListDao().updateEstimatedTotal(updated, 0.0)
            assertEquals(0.0, db.shoppingListDao().getById(id)!!.estimatedUnitPrice, 0.0)
            for (invalid in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
                assertTrue(runCatching { db.shoppingListDao().updateEstimatedTotal(updated, invalid) }.isFailure)
            }
            assertTrue(db.groceryDao().getAllItemsOnce().isEmpty())
            assertTrue(db.groceryDao().getPurchaseHistory().first().isEmpty())
        } finally { db.close() }
    }

    @Test fun householdEstimateIsAttributedAndQueuedWhileStaleScopeAndQuantityCannotOverwrite(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            db.useTestAccount("estimate-alice")
            val sessions = SessionManager(db)
            val home = sessions.createHousehold("Estimate family")
            SharingSchema.install(db.openHelper.writableDatabase)
            db.sharingDao().household(CloudHousehold(home.householdId, "http://127.0.0.1:8791/", "estimate-family"))
            val id = db.shoppingListDao().insertManual(draft("Household")).toInt()
            val original = db.shoppingListDao().getById(id)!!
            val revisionBefore = db.sharingDao().pending().first().single { it.type == "shopping" && it.localKey == id.toString() }.revision
            db.shoppingListDao().updateEstimatedTotal(original, 10.5)
            val updated = db.shoppingListDao().getById(id)!!
            assertEquals(10.5, updated.quantityNeeded * updated.estimatedUnitPrice, 0.000001)
            assertEquals("Updated", updated.lastModifiedAction)
            assertNotNull(updated.lastModifiedByName)
            val queued = db.sharingDao().pending().first().single { it.type == "shopping" && it.localKey == id.toString() }
            assertTrue(queued.dirty && !queued.deleted && queued.revision > revisionBefore)
            sessions.selectHousehold(null)
            assertTrue(runCatching { db.shoppingListDao().updateEstimatedTotal(original, 1.0) }.isFailure)
            db.useTestAccount("estimate-ben")
            assertTrue(runCatching { db.shoppingListDao().updateEstimatedTotal(original, 1.0) }.isFailure)
            db.useTestAccount("estimate-alice"); sessions.selectHousehold(home.householdId)
            db.shoppingListDao().update(updated.copy(quantityNeeded = 4))
            assertTrue(runCatching { db.shoppingListDao().updateEstimatedTotal(original, 1.0) }.isFailure)
            assertTrue(db.groceryDao().getPurchaseHistory().first().isEmpty())
        } finally { db.close() }
    }
}
