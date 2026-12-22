package com.faire.shop_integration.faire.brand

import com.faire.brands.BrandEvent
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.shop_integration.link.brand.ShopifySalesChannelUnlinkPublisher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandEventConsumer @Inject internal constructor(
    private val shopifySalesChannelUnlinkPublisher: ShopifySalesChannelUnlinkPublisher,
) : BatchReplicatedExposedEntityEventConsumer<DbFaireBrand, BrandEvent, BRAND>() {
    override fun onCreatedOrUpdatedEntity(session: WriteSession, dbEntity: DbFaireBrand, event: BrandEvent) {
        shopifySalesChannelUnlinkPublisher.publishIfRejectedForFraud(
            session = session,
            brandToken = event.token,
            brandState = event.state,
        )
    }
}
