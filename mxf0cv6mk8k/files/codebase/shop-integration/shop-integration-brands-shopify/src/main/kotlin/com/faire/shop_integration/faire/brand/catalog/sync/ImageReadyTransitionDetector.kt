package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.changetracking.ChangeSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal object ImageReadyTransitionDetector {
    fun hasImageTransitionedToReady(changeSet: ChangeSet): Boolean {
        val imagesChange = changeSet[DbPosProduct::imagesV2] ?: return false
        return imagesChange.updated.values.any { imageChangeSet ->
            imageChangeSet[DbPosImageV2::status]?.newValue == DbPosImageV2.Status.READY
        }
    }
}
