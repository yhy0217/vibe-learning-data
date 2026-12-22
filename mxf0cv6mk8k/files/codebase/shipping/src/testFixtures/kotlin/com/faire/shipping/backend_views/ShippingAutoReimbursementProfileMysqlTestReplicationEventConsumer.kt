package com.faire.shipping.backend_views

import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.AutoReimbursementProfileEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingAutoReimbursementProfileMysqlTestReplicationEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<
        DbTestShippingAutoReimbursementProfile,
        AutoReimbursementProfileEvent,
        BRAND,
        >()
