package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipments.ShippingOriginManagedBy as EventShippingOriginManagedBy

/**
 * Queries for the Layout replica of [DbBrandShippingOrigin].
 */
internal object BrandShippingOriginQueries {
    /**
     * Returns the default shipping origin for [brandToken], reproducing the monolith
     * `BrandShippingOriginQueries.getDefaultShippingOriginForBrand` behavior: only defaults whose
     * [managedBy] matches [preferredManagedBy], with the most-recently-created (`sourceCreatedAt`)
     * winning when multiple match. Returns null when no matching default exists.
     */
    fun getDefaultShippingOriginForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        preferredManagedBy: ShippingOriginManagedBy = ShippingOriginManagedBy.BRAND,
    ): DbBrandShippingOrigin? {
        val matchingPreferred = session.createYawnCriteria(DbBrandShippingOriginTable) { brandShippingOrigins ->
            addEq(brandShippingOrigins.brandToken, brandToken)
            addIsNull(brandShippingOrigins.deletedAt)
            addEq(brandShippingOrigins.isDefault, true)
            addEq(brandShippingOrigins.managedBy, preferredManagedBy.toEventManagedBy())
        }.list()
        return matchingPreferred.maxByOrNull { it.sourceCreatedAt }
    }
}

private fun ShippingOriginManagedBy.toEventManagedBy(): EventShippingOriginManagedBy = when (this) {
    ShippingOriginManagedBy.BRAND -> EventShippingOriginManagedBy.BRAND
    ShippingOriginManagedBy.FAIRE -> EventShippingOriginManagedBy.FAIRE
}
