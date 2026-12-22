package com.faire.shipping.fulfillment.service

/**
 * Derives a bundle's on-hand quantity from its components.
 *
 * A bundle is fulfilled by picking each of its components, so the number of bundles that can be assembled is limited
 * by the scarcest component: `min over components of floor(componentOnHand / quantityPerBundle)`. The result is then
 * converted from vendor (bundle) units to Faire units via the bundle option's [unitMultiplier], matching the main
 * inventory sync.
 */
internal object BundleInventoryCalculator {
    fun computeBundleOnHand(components: List<VendorBundleComponent>, unitMultiplier: Long): Long {
        // A bundle with no known components cannot be assembled, so it is unavailable.
        if (components.isEmpty()) {
            return 0L
        }

        val assemblableBundles = components.minOf { component ->
            // Guard against bad vendor data: a non-positive quantity, or a negative on-hand, blocks assembly (a
            // component can never contribute fewer than 0 assemblable bundles).
            if (component.quantityPerBundle <= 0L) {
                0L
            } else {
                component.onHandQuantity.coerceAtLeast(0L) / component.quantityPerBundle
            }
        }

        return assemblableBundles * unitMultiplier
    }
}
