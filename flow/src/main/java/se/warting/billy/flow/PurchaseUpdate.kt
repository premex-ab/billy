package se.warting.billy.flow

/**
 * Observation of a single Play checkout, never proof of payment or entitlement.
 * PENDING may advance to PURCHASED. UNOBSERVABLE indicates missing or ambiguous
 * attribution. Neither a purchase nor a provider message is passed to the observer.
 */
public enum class PurchaseUpdate {
    CANCELED, FAILED, PENDING, PURCHASED, UNKNOWN, UNOBSERVABLE
}
