package com.faire.shipments.pickups

/**
 * Shared request deadlines for pickup RPC handlers that call external carrier vendor APIs
 * (FedEx, UPS, DHL) via [ScheduledPickupService].
 *
 * The default platform request deadline can be too tight for these carrier endpoints.
 *
 * Used as the `@Deadline` on pickup RPC actions such as `CreatePickupRPCAction` and
 * `GetPickupRateRPCAction`.
 */
internal object PickupsTimeouts {
    /**
     * Extended request deadline for pickup RPCs that fan out to external carrier vendor APIs.
     *
     * Pickup timeout determined based on live traffic observations and can be adjusted if
     * carrier API characteristics change.
     */
    const val PICKUPS_EXTERNAL_VENDOR_EXTENDED_TIMEOUT = 100L
}
