[![Maven Central](https://maven-badges.herokuapp.com/maven-central/se.warting.billy/flow/badge.png)](https://maven-badges.herokuapp.com/maven-central/se.warting.se.warting.billy/flow)

# Billy the android

Our goal is to make a modern api of BillingClient so that it is easier to use in compose world.
This library is still early beta and APIs for usages will be changes!

## How to include in your project

The library is available via MavenCentral:

```groovy
allprojects {
    repositories {
        // ...
        mavenCentral()
    }
}
```

<details>
<summary>Snapshots of the development version are available in Sonatype's snapshots repository.</summary>
<p>

[![Sonatype Nexus (Snapshots)](https://img.shields.io/nexus/s/se.warting.billy/flow?server=https%3A%2F%2Foss.sonatype.org)](https://oss.sonatype.org/content/repositories/snapshots/se/warting/billy/flow/)

```groovy
allprojects {
    repositories {
        // ...
        maven {
            url 'https://oss.sonatype.org/content/repositories/snapshots/'
        }
    }
}
```

</p>
</details>

Add it to your module dependencies:

```
dependencies {
    implementation("se.warting.billy:flow:<latest_version>")
}
```

## How to use

### Individual Product Status

All you need to do is to call collect the state of an Product and then call `buy()` when it is ready:

```
val earlyBirdProduct = Product.Subscription("early_bird")
val earlyBirdProductStatus by earlyBirdProduct.statusFlow.collectAsState(
    initial = ProductStatus.Loading(earlyBirdProduct)
)

when (val earlyBirdProduct = earlyBirdProductStatus) {
    is ProductStatus.Available -> {
        Text("Available to buy!")
        Button(onClick = {
            // Launch buy flow
            earlyBirdProduct.buy(offer)
        }) {
            Text(text = "buy")
        }
    }
    is ProductStatus.Loading -> Text("Loading....")
    is ProductStatus.Unavailable -> Text("Unavailable")
    is ProductStatus.Owned -> Text("Owned")
}

```

### Discover All Available Products

You can now discover all available products without knowing their IDs beforehand:

```
// First, configure which product IDs you want to discover
LaunchedEffect(Unit) {
    BillingProvider.instance.configureSubscriptionProducts(
        listOf("premium_monthly", "premium_yearly", "early_bird")
    )
    BillingProvider.instance.configureInAppProducts(
        listOf("remove_ads", "extra_features", "unlock_content")
    )
}

// Then collect all available products
val availableSubscriptions by BillingProvider.instance.getAvailableSubscriptions()
    .collectAsState(initial = emptyList())
val availableInAppProducts by BillingProvider.instance.getAvailableInAppProducts()
    .collectAsState(initial = emptyList())

// Display all available subscriptions
LazyColumn {
    items(availableSubscriptions) { productDetails ->
        Text("Subscription: ${productDetails.name}")
        Text("Price: ${productDetails.subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.firstOrNull()?.formattedPrice}")
    }
}

// Display all available in-app products
LazyColumn {
    items(availableInAppProducts) { productDetails ->
        Text("Product: ${productDetails.name}")
        Text("Price: ${productDetails.oneTimePurchaseOfferDetails?.formattedPrice}")
    }
}
```

For a full implementation
see: [Full sample](app/src/main/java/se/warting/sampleapp/compose/ComposeBillingScreen.kt)

### Observe a single checkout

For a single-product flow, pass the same product and obfuscated account used in the Play parameters.
Call this on the main thread. The return value describes the launch only.

```kotlin
val launch = BillingProvider.instance.buyWithUpdates(params, productId, accountId) { update ->
    // Handle a PurchaseUpdate without receiving a Purchase, credentials or provider text.
    showCheckoutStatus(update)
}
```

Updates are posted to the main thread after an accepted launch. Billy keeps its existing acknowledgement
behavior. Verify ownership independently, including after process death. Never grant access or record
revenue from this observer. Avoid capturing an Activity or billing parameters in the callback.

Play does not supply a launch ID. The first matching purchase must reference the product and obfuscated account and must not predate launch.
While a payment is pending, only the same purchase can advance. The SDK keeps up to 32 fingerprints
in process memory to reject replays. Neither fingerprints nor purchase tokens leave the listener via
this API. Cancellations and failures without purchase data use the single open checkout. Unrelated
updates and inventory queries do not complete it. Overlapping launches, ambiguous matches and an
expired observation window (ten minutes) can yield `UNOBSERVABLE`. Process death drops the observer.
A manually constructed provider without the built-in listener also reports `UNOBSERVABLE`.

## Test your apps products
If you want to load your own products in the sample app you can do so by adding your apps package
name to local.properties file like this:

```
APPLICATION_ID=your.app.id
```

## Notes

There is no need to initiate the BillingClient we are doing it for you! see: [BillingInitializer](lib/src/main/java/se/warting/billy/flow/BillingInitializer.kt)
