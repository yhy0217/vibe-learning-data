package com.faire.shop_integration.faire.brand

import com.faire.blacklister.BlacklistEvent
import com.faire.common.TokenType.BLACKLIST
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.shop_integration.link.brand.ShopifySalesChannelUnlinkPublisher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandBlacklistEventConsumer @Inject internal constructor(
    private val shopifySalesChannelUnlinkPublisher: ShopifySalesChannelUnlinkPublisher,
) : BatchReplicatedExposedEntityEventConsumer<DbFaireBrandBlacklist, BlacklistEvent, BLACKLIST>() {
    override fun shouldConsume(event: BlacklistEvent): Boolean {
        return event.brandToken != null && super.shouldConsume(event)
    }

    override fun onCreatedOrUpdatedEntity(
        session: WriteSession,
        dbEntity: DbFaireBrandBlacklist,
        event: BlacklistEvent,
    ) {
        shopifySalesChannelUnlinkPublisher.publishIfBrandBlacklisted(
            session = session,
            brandToken = dbEntity.brandToken,
            action = event.action,
            removedFromBlacklist = event.deleted,
        )
    }
}
