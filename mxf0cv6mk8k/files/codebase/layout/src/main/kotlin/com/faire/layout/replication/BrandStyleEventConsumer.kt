package com.faire.layout.replication

import com.faire.brand.style.BrandStyleEvent
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandStyle
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandStyleEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<DbBrandStyle, BrandStyleEvent, BRAND>()
