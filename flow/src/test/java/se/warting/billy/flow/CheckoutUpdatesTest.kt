package se.warting.billy.flow

import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.Purchase.PurchaseState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import se.warting.billy.flow.internal.CheckoutUpdates
import se.warting.billy.flow.internal.PlayUpdate

class CheckoutUpdatesTest {
    private val posted = mutableListOf<() -> Unit>()
    private val timers = mutableListOf<() -> Unit>()
    private val results = mutableListOf<PurchaseUpdate>()
    private val updates = CheckoutUpdates({ posted.add(it) }, { timers.add(it) }, now = { 1L })

    private fun begin() = updates.begin("monthly", "fixture") { results.add(it) }

    private fun purchase(
        state: Int = PurchaseState.PURCHASED,
        product: String = "monthly",
        account: String? = "fixture",
        key: Byte = 1,
        purchasedAt: Long = 1L,
    ) = PlayUpdate(listOf(product), account, state, purchasedAt, listOf(key))

    private fun dispatch() {
        posted.forEach { it() }
        posted.clear()
    }

    @Test
    fun onlyMatchingPurchaseAdvancesPendingOnceAndPostsAfterLaunch() {
        begin()
        val pending = purchase(PurchaseState.PENDING)
        repeat(2) { updates.updated(BillingResponseCode.OK, listOf(pending)) }
        updates.updated(BillingResponseCode.OK, listOf(purchase(key = 2)))
        updates.updated(BillingResponseCode.USER_CANCELED, emptyList())
        repeat(2) { updates.updated(BillingResponseCode.OK, listOf(purchase())) }
        timers.single()()
        assertTrue(results.isEmpty())
        dispatch()
        assertEquals(listOf(PurchaseUpdate.PENDING, PurchaseUpdate.PURCHASED), results)
    }

    @Test
    fun rejectUnrelatedAccountsProductsAndRedeliveryOnRetry() {
        begin()
        val unrelated = listOf(
            purchase(product = "other", key = 2),
            purchase(account = "other", key = 2),
            purchase(account = null, key = 2),
        )
        updates.updated(BillingResponseCode.OK, unrelated)
        updates.updated(BillingResponseCode.OK, unrelated + purchase())
        begin()
        timers.first()()
        updates.updated(BillingResponseCode.OK, listOf(purchase()))
        updates.updated(BillingResponseCode.USER_CANCELED, emptyList())
        dispatch()
        assertEquals(listOf(PurchaseUpdate.PURCHASED, PurchaseUpdate.CANCELED), results)
    }

    @Test
    fun rejectedAndUnsolicitedUpdatesNeverCreateAnOutcome() {
        updates.updated(BillingResponseCode.OK, listOf(purchase()))
        val key = begin()
        updates.updated(BillingResponseCode.OK, listOf(purchase()))
        updates.rejected(key)
        updates.updated(BillingResponseCode.USER_CANCELED, emptyList())
        timers.single()()
        dispatch()
        assertTrue(results.isEmpty())
    }

    @Test
    fun ambiguousExpiredOrOverlappingAttemptsNeverClaimSuccess() {
        begin()
        updates.updated(BillingResponseCode.OK, listOf(purchase(), purchase(key = 2)))
        begin()
        timers.last()()
        begin()
        begin()
        updates.updated(BillingResponseCode.OK, listOf(purchase()))
        dispatch()
        val missing = PurchaseUpdate.UNOBSERVABLE
        assertEquals(listOf(missing, missing, missing, missing), results)
    }

    @Test
    fun stalePurchasesAndUnrelatedErrorsCannotResolveNewLaunch() {
        begin()
        updates.updated(BillingResponseCode.OK, listOf(purchase(purchasedAt = 0)))
        updates.updated(BillingResponseCode.ERROR, listOf(purchase(account = "other")))
        updates.updated(BillingResponseCode.OK, listOf(purchase(key = 2)))
        dispatch()
        assertEquals(listOf(PurchaseUpdate.PURCHASED), results)
    }

    @Test
    fun emptyUnknownAndFailedUpdatesStayDistinctFromPurchases() {
        begin()
        updates.updated(BillingResponseCode.OK, emptyList())
        begin()
        updates.updated(BillingResponseCode.OK, listOf(purchase(PurchaseState.UNSPECIFIED_STATE)))
        begin()
        updates.updated(BillingResponseCode.SERVICE_DISCONNECTED, emptyList())
        dispatch()
        assertEquals(listOf(PurchaseUpdate.UNKNOWN, PurchaseUpdate.UNKNOWN, PurchaseUpdate.FAILED), results)
    }
}
