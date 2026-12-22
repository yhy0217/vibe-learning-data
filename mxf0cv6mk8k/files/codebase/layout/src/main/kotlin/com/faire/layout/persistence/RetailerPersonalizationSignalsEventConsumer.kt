package com.faire.layout.persistence

import com.faire.core.event.ExposedReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.RetailerPersonalizationSignalsEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_PROFILE_INFO)
internal class RetailerPersonalizationSignalsEventConsumer @Inject constructor() :
    ExposedReplicatedEntityEventConsumer<DbRetailerPersonalizationSignal, RetailerPersonalizationSignalsEvent>()
