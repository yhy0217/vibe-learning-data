package com.faire.carts.replication

import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.RetailerEvent
import com.faire.settings.audience.AudienceProfileLookup
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartsRetailerSettingAudienceCacheInvalidator @Inject internal constructor(
    private val audienceProfileLookup: AudienceProfileLookup,
) : BatchEventConsumer<RetailerEvent> {
    override fun consumeBatch(events: List<RetailerEvent>) =
        audienceProfileLookup.invalidateAudienceProfiles(events.mapToSet { it.token.id })
}
