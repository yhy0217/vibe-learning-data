package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.persistence.MigratingEntityRouter
import com.faire.shipments.backend_views.BrandOrderRoutingKeyResolver
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolve-then-route for ingresses that hold only a `Token<BRAND_ORDER>`: recovers the owning brand
 * via [BrandOrderRoutingKeyResolver] and routes Main-shipping writes to that brand's database. Must
 * run before any DB access in the scope locks the `DatabaseSelector`.
 */
@Singleton
class BrandOrderOwnerRouter @Inject internal constructor(
    private val migratingEntityRouter: MigratingEntityRouter,
    private val brandOrderRoutingKeyResolver: BrandOrderRoutingKeyResolver,
) {
    /** Routes to Main-shipping's unkeyed-lookup database if the brand order does not resolve. */
    fun routeByBrandOrderOwner(brandOrderToken: Token<BRAND_ORDER>) {
        val brandToken = brandOrderRoutingKeyResolver.resolveBrandToken(brandOrderToken)
        if (brandToken == null) {
            migratingEntityRouter.routeToUnkeyedDatabase(MainShippingDbMigrationConfiguration)
        } else {
            migratingEntityRouter.route(MainShippingDbMigrationConfiguration, brandToken)
        }
    }
}
