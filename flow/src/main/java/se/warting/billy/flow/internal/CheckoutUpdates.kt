package se.warting.billy.flow.internal

import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.Purchase.PurchaseState
import se.warting.billy.flow.PurchaseUpdate

/** Transient input only. Never expose the Play payload to an observer. */
internal class PlayUpdate(
    val products: List<String>,
    val account: String?,
    val state: Int,
    val purchasedAt: Long,
    val fingerprint: List<Byte>,
)

/** Play supplies a single listener and no launch ID. Never attribute a refresh or an unrelated purchase. */
internal class CheckoutUpdates(
    private val post: (() -> Unit) -> Unit,
    private val expireLater: (() -> Unit) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Attempt(
        val product: String,
        val account: String,
        val observer: (PurchaseUpdate) -> Unit,
        val startedAt: Long,
    ) {
        val key = Any()
        var pending: List<Byte>? = null
    }

    private var active: Attempt? = null
    private val seen = LinkedHashSet<List<Byte>>()

    /** Main-thread dispatch defers even a synchronous listener until the launch result is known. */
    fun launch(
        product: String,
        account: String,
        observer: (PurchaseUpdate) -> Unit,
        buy: () -> BillingResult?,
    ): BillingResult? {
        var accepted = false
        val key = begin(product, account) { if (accepted) observer(it) }
        try {
            val result = buy()
            accepted = result?.responseCode == BillingResponseCode.OK
            return result
        } finally {
            if (!accepted) rejected(key)
        }
    }

    @Synchronized
    fun begin(product: String, account: String, observer: (PurchaseUpdate) -> Unit): Any {
        val overlapping = active?.let { it.pending == null } == true
        clear()
        val attempt = Attempt(product, account, observer, now())
        val key = attempt.key
        active = attempt
        if (overlapping || product.isBlank() || account.isBlank()) {
            clear()
        } else {
            expireLater { expire(key) }
        }
        return key
    }

    @Synchronized
    fun rejected(key: Any) {
        if (active?.key === key) active = null
    }

    @Synchronized
    fun clear() {
        active?.let { deliver(it, PurchaseUpdate.UNOBSERVABLE) }
    }

    @Synchronized
    private fun expire(key: Any) {
        if (active?.key === key) clear()
    }

    @Synchronized
    fun updated(code: Int, purchases: List<PlayUpdate>) {
        val attempt = active
        val outcome = when {
            attempt == null -> null
            code != BillingResponseCode.OK && (attempt.pending != null || purchases.isNotEmpty()) -> null
            code == BillingResponseCode.USER_CANCELED -> PurchaseUpdate.CANCELED
            code != BillingResponseCode.OK -> PurchaseUpdate.FAILED
            purchases.isEmpty() && attempt.pending == null -> PurchaseUpdate.UNKNOWN
            else -> match(attempt, purchases)
        }
        // Record even unobserved purchases so a replay cannot be attached to a later checkout.
        if (code == BillingResponseCode.OK) {
            purchases.forEach {
                seen.add(it.fingerprint)
                if (seen.size > RECENT_PURCHASES) seen.remove(seen.first())
            }
        }
        if (attempt != null && outcome != null) deliver(attempt, outcome)
    }

    private fun match(attempt: Attempt, purchases: List<PlayUpdate>): PurchaseUpdate? {
        val matches = purchases.filter {
            val samePurchase = if (attempt.pending != null) {
                attempt.pending == it.fingerprint
            } else {
                it.purchasedAt >= attempt.startedAt && it.fingerprint !in seen
            }
            samePurchase && attempt.product in it.products && it.account == attempt.account
        }
        val purchase = matches.singleOrNull()
        return when {
            matches.isEmpty() -> null
            purchase == null || purchase.fingerprint.isEmpty() -> PurchaseUpdate.UNOBSERVABLE
            purchase.state == PurchaseState.PENDING && attempt.pending != null -> null
            purchase.state == PurchaseState.PENDING -> {
                attempt.pending = purchase.fingerprint
                PurchaseUpdate.PENDING
            }
            purchase.state == PurchaseState.PURCHASED -> PurchaseUpdate.PURCHASED
            else -> PurchaseUpdate.UNKNOWN
        }
    }

    private fun deliver(attempt: Attempt, outcome: PurchaseUpdate) {
        if (outcome != PurchaseUpdate.PENDING) active = null
        val observer = attempt.observer
        post { observer(outcome) }
    }

    private companion object {
        const val RECENT_PURCHASES = 32
    }
}
