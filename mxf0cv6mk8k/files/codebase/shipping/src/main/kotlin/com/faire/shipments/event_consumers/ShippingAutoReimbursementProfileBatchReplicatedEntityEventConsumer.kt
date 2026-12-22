package com.faire.shipments.event_consumers

import com.faire.common.TokenType.BRAND
import com.faire.core.event.CrdbBatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.AutoReimbursementProfileEvent
import com.faire.shipping.persistence.entities.DbShippingAutoReimbursementProfile
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingAutoReimbursementProfileBatchReplicatedEntityEventConsumer @Inject constructor() :
    CrdbBatchReplicatedExposedEntityEventConsumer<
        DbShippingAutoReimbursementProfile,
        AutoReimbursementProfileEvent,
        BRAND,
        >()
