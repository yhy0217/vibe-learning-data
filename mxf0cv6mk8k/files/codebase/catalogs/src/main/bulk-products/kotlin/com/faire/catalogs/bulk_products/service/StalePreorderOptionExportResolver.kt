@file:TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)

package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.persistence.queries.BrandCatalogExportQueries.DISCONTINUED_PRODUCTS_STALENESS_PERIOD
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import org.joda.time.DateTime

internal object StalePreorderOptionExportResolver {
    fun keepsStaleOptions(exportFilters: ExportProductFilters): Boolean {
        val selectsProducts = !exportFilters.productTokens.isNullOrEmpty() ||
            !exportFilters.productOptionTokensByProductToken.isNullOrEmpty()
        val filtersToPreorder = exportFilters.productFilters?.brandProductFilters.orEmpty().any {
            it.productViewColumn == ProductViewColumn.PREORDERABLE && it.booleanValue == true
        }
        return selectsProducts || filtersToPreorder
    }

    fun shouldExport(
        product: Product,
        option: ProductOption,
        keepsStaleOptions: Boolean,
        now: DateTime,
    ): Boolean {
        val isFresh = option.getExpectedShippingWindow()?.end
            ?.plusDays(DISCONTINUED_PRODUCTS_STALENESS_PERIOD)
            ?.let { it >= now }
            ?: true
        if (isFresh) return true
        val isLive = product.lifecycleState == PUBLISHED && option.lifecycleState == PUBLISHED
        return keepsStaleOptions && !isLive
    }
}
