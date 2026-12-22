package com.faire.brand_page_search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.TRENDING
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse.Suggestion
import com.faire.proto.data.LayoutProduct
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.PRODUCT as PRODUCT_SUGGESTION

private const val PRODUCT_NAME = "Soy Candle"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class BrandPageSearchSuggestionProductDataProducerTest {
    private val mockWireCache = mockk<WireCache>(relaxed = true)

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(LayoutComponentTestModule(installSettingsModules = true))
            bind<WireCache>().toInstance(mockWireCache)
        }
    }

    @Inject
    private lateinit var producer: BrandPageSearchSuggestionProductDataProducer

    private val productToken: Token<PRODUCT> = Token.generate()

    @BeforeEach
    fun setUp() {
        mockkObject(DbProduct.Companion)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(DbProduct.Companion)
    }

    @Test
    fun `empty suggestions returns empty map`() {
        val result = producer.produce(partitioned())

        assertThat(result).isEmpty()
    }

    @Test
    fun `blank product token is ignored`() {
        val result = producer.produce(partitioned(Suggestion(productToken = "", suggestionType = PRODUCT_SUGGESTION)))

        assertThat(result).isEmpty()
    }

    @Test
    fun `non-product suggestions are ignored`() {
        val result = producer.produce(partitioned(Suggestion(query = "candles", suggestionType = TRENDING)))

        assertThat(result).isEmpty()
    }

    @Test
    fun `valid product token returns product from wire cache`() {
        val product = LayoutProduct(token = productToken.id, name = PRODUCT_NAME)
        every { mockWireCache.getProductsByTokens(any()) } returns mapOf(productToken to product)

        val result = producer.produce(
            partitioned(Suggestion(productToken = productToken.id, suggestionType = PRODUCT_SUGGESTION)),
        )

        assertThat(result).containsEntry(productToken, product)
    }

    private fun partitioned(vararg suggestions: Suggestion): BrandPageSearchSuggestions {
        return BrandPageSearchSuggestions(
            recentSearchSuggestions = listOf(),
            trendingSearchSuggestions = listOf(),
            productSearchSuggestions = suggestions.toList(),
        )
    }
}
