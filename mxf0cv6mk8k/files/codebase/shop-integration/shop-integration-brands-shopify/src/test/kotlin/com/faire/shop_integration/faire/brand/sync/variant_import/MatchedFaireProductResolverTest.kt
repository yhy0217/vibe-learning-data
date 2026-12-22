package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.shop_integration.faire.brand.sync.variant_import.MatchedFaireProductResolver.Result
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class MatchedFaireProductResolverTest {
    @Test
    fun `returns NoMatch when there are no matched Faire products`() {
        val result = MatchedFaireProductResolver.resolve(
            posProductId = 1L.toId<DbPosProduct>(),
            distinctFaireProductTokens = setOf(),
        )

        assertThat(result).isEqualTo(Result.NoMatch("POS product is not matched to any Faire product"))
    }

    @Test
    fun `returns SingleMatch with the matched token when there is exactly one matched Faire product`() {
        val productToken = Token.generate<PRODUCT>()

        val result = MatchedFaireProductResolver.resolve(
            posProductId = 1L.toId<DbPosProduct>(),
            distinctFaireProductTokens = setOf(productToken),
        )

        assertThat(result).isEqualTo(Result.SingleMatch(productToken))
    }

    @Test
    fun `returns CrossMatch with the posProductId and tokens in the message when there are multiple matched Faire products`() {
        val posProductId = 42L.toId<DbPosProduct>()
        val firstProductToken = Token.generate<PRODUCT>()
        val secondProductToken = Token.generate<PRODUCT>()

        val result = MatchedFaireProductResolver.resolve(
            posProductId = posProductId,
            distinctFaireProductTokens = setOf(firstProductToken, secondProductToken),
        )

        assertThat(result).isInstanceOf<Result.CrossMatch>()
        val reason = (result as Result.CrossMatch).reason
        assertThat(reason).contains("posProductId=$posProductId")
        assertThat(reason).contains(firstProductToken.id)
        assertThat(reason).contains(secondProductToken.id)
    }
}
