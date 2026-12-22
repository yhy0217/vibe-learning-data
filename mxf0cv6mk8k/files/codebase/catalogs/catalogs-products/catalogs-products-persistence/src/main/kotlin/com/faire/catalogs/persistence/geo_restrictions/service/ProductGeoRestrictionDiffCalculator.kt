package com.faire.catalogs.persistence.geo_restrictions.service

/**
 * Computes which [RestrictionKey]s to keep, deactivate, reactivate, or create when replacing a
 * product's geo restrictions with a new incoming set. Existing inactive restrictions are reactivated
 * rather than recreated, so an incoming key that already exists in [existingInactiveKeys] never ends
 * up in [Diff.keysToCreate].
 */
internal object ProductGeoRestrictionDiffCalculator {
    data class Diff(
        val keysToKeep: Set<RestrictionKey>,
        val keysToDeactivate: Set<RestrictionKey>,
        val keysToReactivate: Set<RestrictionKey>,
        val keysToCreate: Set<RestrictionKey>,
    )

    fun calculate(
        existingActiveKeys: Set<RestrictionKey>,
        existingInactiveKeys: Set<RestrictionKey>,
        incomingKeys: Set<RestrictionKey>,
    ): Diff {
        return Diff(
            keysToKeep = existingActiveKeys intersect incomingKeys,
            keysToDeactivate = existingActiveKeys - incomingKeys,
            keysToReactivate = existingInactiveKeys intersect incomingKeys,
            keysToCreate = incomingKeys - existingActiveKeys - existingInactiveKeys,
        )
    }
}
