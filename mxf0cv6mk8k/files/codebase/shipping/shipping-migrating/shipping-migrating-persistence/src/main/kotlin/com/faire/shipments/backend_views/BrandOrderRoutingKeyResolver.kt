package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DualDatabaseRoutingKeyResolver
import com.faire.persistence.ReadSession
import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Resolves the owning brand token (the routing key) for inbound `Token<BRAND_ORDER>`s. */
@Singleton
class BrandOrderRoutingKeyResolver @Inject constructor() :
    DualDatabaseRoutingKeyResolver<Token<BRAND_ORDER>, Token<BRAND>>() {
    override val productArea: ProductArea = ProductArea.SHIPPING

    override val probeFailureInvariantKeyPrefix: String = "brand-order-routing-key-resolver"
    override val migrationConfiguration: ServiceMigrationConfiguration<Token<*>> = MainShippingDbMigrationConfiguration

    override fun query(
        session: ReadSession,
        inputs: List<Token<BRAND_ORDER>>,
    ): Map<Token<BRAND_ORDER>, Token<BRAND>> =
        ShippingBrandOrderViewQueries.findByTokens(session, inputs).associate { it.token to it.brandToken }

    fun resolveBrandTokens(brandOrderTokens: List<Token<BRAND_ORDER>>): Map<Token<BRAND_ORDER>, Token<BRAND>> =
        resolve(brandOrderTokens)

    fun resolveBrandToken(brandOrderToken: Token<BRAND_ORDER>): Token<BRAND>? =
        resolveBrandTokens(listOf(brandOrderToken))[brandOrderToken]
}
