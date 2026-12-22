package com.faire.layout.product_page

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.NotFoundException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.SessionData
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.layout.LayoutBrand

internal object ProductPageVisibilityValidator {
    private val PREVIEWABLE_LIFECYCLE_STATES = setOf(
        LifecycleState.DRAFT,
        LifecycleState.PUBLISHED,
        LifecycleState.UNPUBLISHED,
    )

    fun requireProductVisible(sessionData: SessionData, productToken: Token<PRODUCT>, product: LayoutProduct) {
        if (!isProductVisible(sessionData, product)) throw productNotFound(productToken)
    }

    fun requireBrandVisible(sessionData: SessionData, productToken: Token<PRODUCT>, brand: LayoutBrand) {
        if (!isBrandVisible(sessionData, brand)) throw productNotFound(productToken)
    }

    fun productNotFound(productToken: Token<PRODUCT>): NotFoundException = notFound(
        entityToken = productToken,
        message = "No Product found with token of $productToken",
    )

    private fun isProductVisible(sessionData: SessionData, product: LayoutProduct): Boolean {
        val lifecycleState = product.lifecycleState ?: return false
        if (lifecycleState == LifecycleState.PUBLISHED) return true
        return lifecycleState in PREVIEWABLE_LIFECYCLE_STATES && canPreview(sessionData, product.brandToken)
    }

    private fun isBrandVisible(sessionData: SessionData, brand: LayoutBrand): Boolean =
        brand.active == true || canPreview(sessionData, brand.token)

    private fun canPreview(sessionData: SessionData, brandToken: String?): Boolean =
        sessionData.isFaireWorker || (sessionData.isBrand && sessionData.brandToken?.id == brandToken)
}
