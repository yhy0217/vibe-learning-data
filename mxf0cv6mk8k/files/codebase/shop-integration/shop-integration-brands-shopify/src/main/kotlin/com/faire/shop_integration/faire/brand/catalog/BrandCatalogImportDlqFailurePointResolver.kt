package com.faire.shop_integration.faire.brand.catalog

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.internal_service.BrandCatalogImportFailed.FailurePoint
import com.faire.retailers.internal_service.BrandCatalogImportFailed.FailurePoint.FAIRE_PUSH
import com.faire.retailers.internal_service.BrandCatalogImportFailed.FailurePoint.SHOPIFY_PULL
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.CANCELLED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.CREATED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.ENTITY_RESOLUTION
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.EXPIRED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.FAILED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.PULLED_FROM_SHOPIFY
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.PULLING_FROM_SHOPIFY
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.PUSHING_TO_FAIRE
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.RETRY
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.STARTED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.SUCCEEDED

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal object BrandCatalogImportDlqFailurePointResolver {
    /**
     * Returns null for states where a job being dead-lettered is not a valid failure
     * (the import already reached a terminal state, or is already failed/retrying).
     */
    fun resolve(state: BrandCatalogImportState): FailurePoint? {
        return when (state) {
            CREATED, STARTED, PULLING_FROM_SHOPIFY -> SHOPIFY_PULL
            PULLED_FROM_SHOPIFY, PUSHING_TO_FAIRE -> FAIRE_PUSH
            FAILED, SUCCEEDED, CANCELLED, RETRY, EXPIRED, ENTITY_RESOLUTION -> null
        }
    }
}
