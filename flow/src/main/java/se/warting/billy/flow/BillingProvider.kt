package se.warting.billy.flow

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import androidx.lifecycle.ProcessLifecycleOwner
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import se.warting.billy.flow.internal.AndroidActivityProvider
import se.warting.billy.flow.internal.AndroidPurchaseLauncher
import se.warting.billy.flow.internal.AndroidPurchasesObserver
import se.warting.billy.flow.internal.AndroidPurchasesUpdatedListener
import se.warting.billy.flow.internal.CheckoutUpdates

/**
 * Used to hold the reference to check and observe application billing status.
 *
 * @see BillingClient
 * @see PurchaseLauncher
 * @see PurchaseObserver
 */
public class BillingProvider constructor(
    public val billingClient: BillingClient,
    private val purchaseLauncher: PurchaseLauncher,
    public val observer: PurchaseObserver,
) : PurchaseObserver by observer {

    private var updates: CheckoutUpdates? = null

    /**
     * Launch one product using the same product and obfuscated account as the supplied parameters.
     * The main-thread observer receives only updates for an accepted launch, after this method
     * returns. Keep observers independent of Activity lifetimes. Observation ends on a terminal
     * result, another launch, process death or after ten minutes. Continue verifying via Play.
     */
    @MainThread
    public fun buyWithUpdates(
        billingFlowParams: BillingFlowParams,
        productId: String,
        obfuscatedAccountId: String,
        onUpdate: (PurchaseUpdate) -> Unit,
    ): BillingResult? {
        val router = updates
        if (router == null) {
            val result = buy(billingFlowParams)
            if (result?.responseCode == BillingClient.BillingResponseCode.OK) {
                Handler(Looper.getMainLooper()).post { notifyObserver(onUpdate, PurchaseUpdate.UNOBSERVABLE) }
            }
            return result
        }
        val observer: (PurchaseUpdate) -> Unit = { notifyObserver(onUpdate, it) }
        return router.launch(productId, obfuscatedAccountId, observer) {
            purchaseLauncher.buy(billingFlowParams)
        }
    }

    private fun notifyObserver(observer: (PurchaseUpdate) -> Unit, update: PurchaseUpdate) {
        try {
            observer(update)
        } catch (_: RuntimeException) {
            Log.w("Billy", "Checkout observer failed")
        }
    }

    public fun buy(billingFlowParams: BillingFlowParams): BillingResult? {
        updates?.clear()
        return purchaseLauncher.buy(billingFlowParams)
    }

    /**
     * Configure subscription product IDs that should be available for discovery
     *
     * @param productIds list of subscription product IDs from your Google Play Console
     */
    public override fun configureSubscriptionProducts(productIds: List<String>) {
        observer.configureSubscriptionProducts(productIds)
    }

    /**
     * Configure in-app product IDs that should be available for discovery
     *
     * @param productIds list of in-app product IDs from your Google Play Console
     */
    public override fun configureInAppProducts(productIds: List<String>) {
        observer.configureInAppProducts(productIds)
    }

    public companion object {

        private const val OBSERVATION_MILLIS = 10 * 60 * 1000L
        private var _instance: BillingProvider? = null

        @JvmStatic
        public val instance: BillingProvider
            get() = checkNotNull(_instance) {
                "BillingProvider was not initialized. If you have disabled auto-init ensure you" +
                        " are calling init(context) before using it."
            }

        /**
         * When BillingProvider self-initialization is disabled, BillingProvider.init(context)
         * must be called to manually initialize the BillingProvider instance. Depending on
         * implementation if init() is called more than once (multiple times in app OR in app + test),
         * an IllegalStateException is thrown.
         *
         * Provide an easy way to check if BillingProvider instance is already
         * initialized, before calling BillingProvider.init(context).
         */
        public fun isInitialized(): Boolean = _instance != null

        /**
         * Init method that allows to provide custom parameters for testing purposes.
         */
        public fun init(
            context: Context
        ): BillingProvider {

            val pendingPurchasesParams = PendingPurchasesParams.newBuilder()
                .enablePrepaidPlans()
                .enableOneTimeProducts()
                .build()

            val handler = Handler(context.mainLooper)
            val updates = CheckoutUpdates(
                post = { handler.post(it) },
                expireLater = { handler.postDelayed(it, OBSERVATION_MILLIS) },
            )
            val billingClient = BillingClient.newBuilder(context)
                .setListener(AndroidPurchasesUpdatedListener(updates))
                .enablePendingPurchases(pendingPurchasesParams)
                .build()

            val purchaseObserver = AndroidPurchasesObserver(billingClient).also {
                // Wire to lifecycle ensuring its done in the main thread
                Handler(context.mainLooper).post {
                    ProcessLifecycleOwner.get().lifecycle.addObserver(it)
                }
            }

            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        purchaseObserver.connected(true)
                        purchaseObserver.refreshStatus()
                    }
                }

                override fun onBillingServiceDisconnected() {
                    purchaseObserver.connected(false)
                    // Try to restart the connection on the next request to
                    // Google Play by calling the startConnection() method.
                }
            })

            val billingLauncher = AndroidPurchaseLauncher(
                billingClient,
                AndroidActivityProvider().also {
                    (context.applicationContext as Application).registerActivityLifecycleCallbacks(
                        it
                    )
                })

            _instance =
                BillingProvider(billingClient, billingLauncher, purchaseObserver).also { it.updates = updates }

            return _instance!!
        }
    }
}
