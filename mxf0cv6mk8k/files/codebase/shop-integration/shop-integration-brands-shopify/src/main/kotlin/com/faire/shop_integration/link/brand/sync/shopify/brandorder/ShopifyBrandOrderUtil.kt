package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelMigrationInfoQueries
import jakarta.inject.Inject
import java.time.Duration
import java.time.Instant

// Shopify only allows us to operate on orders within 60 days of their creation
private val MAXIMUM_ORDER_LOOK_BACK_DURATION = Duration.ofDays(60)

internal class ShopifyBrandOrderUtil @Inject internal constructor(
    private val clock: Clock,
) {
    fun getSalesChannelLinkedAtThreshold(
        session: ReadSession,
        dbPosLink: DbPosLink,
    ): Instant? {
        val integrationLinkedAt = dbPosLink.linkedAt

        // We do not update dbPosLink.linkedAt when the integration is migrated to the Sales Channel App, so we need to also
        // check migrated at
        val salesChannelMigratedAt = ShopifySalesChannelMigrationInfoQueries
            .findCreatedAtByPosLinkId(session, dbPosLink.id)?.let { Instant.ofEpochMilli(it.millis) }

        return listOfNotNull(
            salesChannelMigratedAt,
            integrationLinkedAt,
        ).maxOrNull()
    }

    fun getOrderLookBackThreshold(): Instant {
        return clock.currentInstant().minus(MAXIMUM_ORDER_LOOK_BACK_DURATION)
    }
}
