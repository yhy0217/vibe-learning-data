@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.off_faire_match.RetailerOffFaireMatchManager
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class OffFaireMatchProductsFetcher @Inject constructor(
    private val retailerOffFaireMatchManager: RetailerOffFaireMatchManager,
) : StoresLikeYoursProductsFetcher {
    override fun products(
        retailerToken: Token<RETAILER>,
        limit: Int,
    ): StoresLikeYoursModuleResult<List<Token<PRODUCT>>> {
        return retailerOffFaireMatchManager
            .getVectorSearchMatchedFaireProducts(retailerToken, fetchLimit = limit)
            .asModuleResult()
    }
}
