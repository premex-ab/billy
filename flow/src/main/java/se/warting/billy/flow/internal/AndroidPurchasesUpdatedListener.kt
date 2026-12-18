package se.warting.billy.flow.internal

import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.AcknowledgePurchaseResponseListener
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import se.warting.billy.flow.BillingProvider
import java.security.MessageDigest

internal class AndroidPurchasesUpdatedListener(private val updates: CheckoutUpdates) : PurchasesUpdatedListener {

    private val acknowledgePurchaseResponseListener = AcknowledgePurchaseResponseListener {
    }

    private fun acknowledgePurchase(purchase: Purchase) {
        if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED) {
            if (!purchase.isAcknowledged) {
                val acknowledgePurchaseParams = AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(purchase.purchaseToken)
                BillingProvider.instance.billingClient.acknowledgePurchase(
                    acknowledgePurchaseParams.build(),
                    acknowledgePurchaseResponseListener
                )
            }
        }
    }

    override fun onPurchasesUpdated(
        billingResult: BillingResult,
        purchases: MutableList<Purchase>?
    ) {
        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            for (purchase in purchases) {
                acknowledgePurchase(purchase)
            }
        }
        try {
            updates.updated(billingResult.responseCode, purchases.orEmpty().map { it.observation() })
        } catch (_: RuntimeException) {
            // Diagnostics must not interrupt Play handling or disclose the provider payload.
            updates.clear()
            Log.w("Billy", "Checkout observation unavailable")
        }
    }

    private fun Purchase.observation(): PlayUpdate {
        val fingerprint = purchaseToken.takeIf { it.isNotBlank() }?.let {
            MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toList()
        }.orEmpty()
        return PlayUpdate(
            products,
            accountIdentifiers?.obfuscatedAccountId,
            purchaseState,
            purchaseTime,
            fingerprint,
        )
    }
}
