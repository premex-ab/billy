package se.warting.billy.flow

import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import se.warting.billy.flow.internal.AndroidPurchasesUpdatedListener
import se.warting.billy.flow.internal.CheckoutUpdates

class CheckoutLaunchTest {
    private val posted = mutableListOf<() -> Unit>()
    private val results = mutableListOf<PurchaseUpdate>()
    private val updates = CheckoutUpdates({ posted.add(it) }, expireLater = {})

    private fun dispatch() {
        posted.forEach { it() }
        posted.clear()
    }

    @Test
    fun onlyAcceptedLaunchDeliversSynchronousListenerAndOnlyAfterReturn() {
        for (code in listOf(null, BillingResponseCode.ERROR, BillingResponseCode.OK)) {
            updates.launch("monthly", "fixture", { results.add(it) }) {
                updates.updated(BillingResponseCode.USER_CANCELED, emptyList())
                code?.let { BillingResult.newBuilder().setResponseCode(it).build() }
            }
            assertTrue(results.isEmpty())
            dispatch()
        }
        assertEquals(listOf(PurchaseUpdate.CANCELED), results)
    }

    @Test
    fun playListenerDeliversCancellationWithoutPurchaseData() {
        val listener = AndroidPurchasesUpdatedListener(updates)
        val accepted = BillingResult.newBuilder().setResponseCode(BillingResponseCode.OK).build()
        val cancelled = BillingResult.newBuilder().setResponseCode(BillingResponseCode.USER_CANCELED).build()
        updates.launch("monthly", "fixture", { results.add(it) }) { accepted }
        repeat(2) { listener.onPurchasesUpdated(cancelled, null) }
        dispatch()
        assertEquals(listOf(PurchaseUpdate.CANCELED), results)
    }
}
