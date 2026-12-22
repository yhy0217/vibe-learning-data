package com.faire.shipping.backend_views

import com.faire.brands.BrandEvent
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingBrandMysqlTestReplicationEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<DbTestShippingBrand, BrandEvent, BRAND>()
