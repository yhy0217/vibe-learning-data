package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.off_faire_match.RetailerOffFaireMatchManager
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LIMIT = 40

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class OffFaireMatchProductsFetcherTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val matchManager = mockk<RetailerOffFaireMatchManager>()
    private val source = OffFaireMatchProductsFetcher(matchManager)

    @Test
    fun `returns up to the limit of products matched to the retailer's scraped website`() {
        val matched = listOf("p_one".toToken<PRODUCT>(), "p_two".toToken<PRODUCT>())
        every {
            matchManager.getVectorSearchMatchedFaireProducts(retailerToken, LIMIT)
        } returns matched

        assertThat(source.products(retailerToken, limit = LIMIT))
            .isEqualTo(StoresLikeYoursModuleResult.Available(data = matched))
    }

    @Test
    fun `hides the module when nothing matched`() {
        every {
            matchManager.getVectorSearchMatchedFaireProducts(retailerToken, any())
        } returns listOf()

        assertThat(source.products(retailerToken, limit = LIMIT)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }
}
