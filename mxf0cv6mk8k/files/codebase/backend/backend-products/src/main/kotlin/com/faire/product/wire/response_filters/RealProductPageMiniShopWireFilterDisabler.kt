// WARN: backend-product-owners guarded. This serves retailer Product Detail Page
// traffic, which belongs here. If you route brand traffic or brand-facing behavior
// through this path, explain in the PR why it belongs in backend rather than catalogs.

@file:TagProductArea(ProductArea.PRODUCT_PAGE)

package com.faire.product.wire.response_filters

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val MINI_SHOP_API_REGEX = """api\/v2\/product\/p_.*\/more-from-brand""".toRegex()

@Singleton
internal class RealProductPageMiniShopWireFilterDisabler @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : ProductPageMiniShopWireFilterDisabler {
    override fun shouldDisableWireFilters(): Boolean {
        val encodedPath = actionScopedRequestInformation.getIfInScope()?.encodedPath ?: return false
        return MINI_SHOP_API_REGEX.containsMatchIn(encodedPath)
    }
}
