@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.persistence.queries.BrandProductsQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.trimToNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.TypedCriteria
import com.faire.proto.product.BrandProductsFilterRequest

object BrandProductCriteriaProvider {
    fun brandProductCriteria(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productFilters: BrandProductsFilterRequest?,
        inventoryCountSource: InventoryCountSource,
    ): TypedCriteria<DbCatalogProduct> {
        return BrandProductsQueries.baseWithBrandProductFiltersSearchCriteria(
            session = session,
            brandToken = brandToken,
            productFilters = BrandProductsQueries.InternalProductFilters(
                state = productFilters?.state,
                query = productFilters?.query?.trimToNull(),
                brandAvailability = productFilters?.brandAvailability,
                productTypeFilters = productFilters?.productTypeFilters.orEmpty().associateWith { true },
                brandProductFilters = productFilters?.brandProductFilters.orEmpty(),
            ),
            inventoryCountSource = inventoryCountSource,
        )
    }
}
