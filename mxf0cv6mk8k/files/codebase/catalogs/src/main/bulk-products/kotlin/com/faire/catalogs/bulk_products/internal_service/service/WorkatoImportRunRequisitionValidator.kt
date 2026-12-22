package com.faire.catalogs.bulk_products.internal_service.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.brand.catalog.client.InternalBrandCatalogUpdateRequisitionClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition.State.IN_PROGRESS
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition.State.PENDING_REVIEW
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition.Type.UPDATE_EXISTING_PRODUCTS
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class WorkatoImportRunRequisitionValidator @Inject constructor(
    private val internalBrandCatalogUpdateRequisitionClient: InternalBrandCatalogUpdateRequisitionClient,
) {
    fun requireLinkable(requisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>) {
        val requisition = internalBrandCatalogUpdateRequisitionClient.getRequisition(requisitionToken)
            ?: throw badRequest(REQUISITION_NOT_FOUND_MESSAGE)
        if (requisition.type != UPDATE_EXISTING_PRODUCTS) {
            throw badRequest(REQUISITION_NOT_UPDATE_EXISTING_PRODUCTS_MESSAGE)
        }
        if (requisition.state !in LINKABLE_STATES) {
            throw badRequest(REQUISITION_NOT_OPEN_MESSAGE)
        }
    }

    internal companion object {
        private val LINKABLE_STATES = setOf(PENDING_REVIEW, IN_PROGRESS)

        internal const val REQUISITION_NOT_FOUND_MESSAGE = "Requisition not found"
        internal const val REQUISITION_NOT_UPDATE_EXISTING_PRODUCTS_MESSAGE =
            "Only UPDATE_EXISTING_PRODUCTS requisitions are supported"
        internal const val REQUISITION_NOT_OPEN_MESSAGE = "Requisition must be pending review or in progress"
    }
}
