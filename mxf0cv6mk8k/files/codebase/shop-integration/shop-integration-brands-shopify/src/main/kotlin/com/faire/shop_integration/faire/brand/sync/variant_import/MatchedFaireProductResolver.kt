package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal object MatchedFaireProductResolver {
    sealed interface Result {
        data class SingleMatch(val productToken: Token<PRODUCT>) : Result
        data class NoMatch(val reason: String) : Result
        data class CrossMatch(val reason: String) : Result
    }

    fun resolve(posProductId: Id<DbPosProduct>, distinctFaireProductTokens: Set<Token<PRODUCT>>): Result {
        return when (distinctFaireProductTokens.size) {
            0 -> Result.NoMatch("POS product is not matched to any Faire product")
            1 -> Result.SingleMatch(distinctFaireProductTokens.single())
            else -> Result.CrossMatch(
                "Cross match: POS product [posProductId=$posProductId] has variant options matched to multiple " +
                    "Faire products, so we don't know which one to import new options into: " +
                    "$distinctFaireProductTokens. Match every variant option of this POS product to the same " +
                    "single Faire product to resolve.",
            )
        }
    }
}
