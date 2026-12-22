package com.faire.layout.persistence

/**
 * Identifies who manages a brand shipping origin, mirroring the monolith
 * `com.faire.shipments.profile.ShippingOriginManagedBy` without depending on the monolith module.
 *
 * [BRAND] is the brand's own ship-from location.
 * [FAIRE] is a Faire-managed facility such as the Fulfilled-by-Faire warehouse.
 */
enum class ShippingOriginManagedBy {
    BRAND,
    FAIRE,
}
