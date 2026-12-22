package com.faire.catalogs.brand.service

import com.faire.catalogs.persistence.queries.EventSubscriptionQueries
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class CatalogsBrandProductsPageService @Inject constructor(
    private val transactor: Transactor,
) {
    /**
     * Returns the count of unique users who have subscribed to back-in-stock notifications
     * for at least one of the brand's out-of-stock product options.
     *
     * Multiple users from the same retailer will be counted as distinct users
     */
    fun getBackInStockSubscribedUsersCountForBrand(
        brandToken: Token<TokenType.BRAND>,
    ): Long {
        return transactor.callPrimaryReadOnly { session ->
            EventSubscriptionQueries.getUniqueSubscribedUsersCountByBrand(
                session = session,
                brandToken = brandToken,
            )
        }
    }
}
