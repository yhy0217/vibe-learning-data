package com.faire.brand

/**
 * The duty classification [BrandPageShippingDetailsBuilder] takes as an input.
 *
 * It is a plain input type, not a seam: the backend's `ImportShipmentInfoGenerator.ShipmentDuties` (backend-brands-api,
 * which carries backend persistence and so cannot be depended on from this module) and Layout's
 * `LayoutImportShipmentInfoGenerator.ShipmentDuties` are two independent enums, and each runtime maps its own onto this
 * one with an exhaustive `when` so that a new value on either side breaks the build rather than being mis-mapped.
 */
enum class ShippingDetailsDutiesStatus {
    NO_DUTIES,
    DUTIES,

    /** US import tariffs, which have their own copy and a made-in-countries breakdown. */
    USA_DUTIES,
    INSIDER_ELIGIBLE_DUTIES,

    /** USMCA-compliant shipments between the US, Canada and Mexico. The brand page adds no duties copy for these. */
    USMCA_DUTIES,
}
