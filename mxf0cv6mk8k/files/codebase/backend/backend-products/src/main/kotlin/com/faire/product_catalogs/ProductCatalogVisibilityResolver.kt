@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.product_catalogs

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CATALOG
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductCatalog
import com.faire.proto.data.ProductCatalog.State.DELETED
import com.faire.proto.data.ProductCatalog.State.UNPUBLISHED

internal object ProductCatalogVisibilityResolver {
    fun checkVisible(
        catalogState: ProductCatalog.State,
        catalogToken: Token<PRODUCT_CATALOG>,
        isOwnerOrEmployee: Boolean,
        isLinkedBrandVideoVisible: Boolean,
    ) {
        when {
            catalogState == DELETED -> throw notFound(catalogToken)
            catalogState == UNPUBLISHED && !isOwnerOrEmployee -> throw notFound(catalogToken)
            !isLinkedBrandVideoVisible -> throw notFound(catalogToken)
        }
    }
}
