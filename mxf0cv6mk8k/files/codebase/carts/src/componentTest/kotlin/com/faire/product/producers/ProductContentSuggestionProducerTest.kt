package com.faire.product.producers

import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.ListingQualitySuggestionFetcher
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.proto.data.Image
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.containsExactly
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class ProductContentSuggestionProducerTest {
    private val listingQualitySuggestionFetcherStub = mockk<ListingQualitySuggestionFetcher>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<ListingQualitySuggestionFetcher>().toInstance(listingQualitySuggestionFetcherStub)
        }
    }

    @Inject
    private lateinit var productContentSuggestionProducer: ProductContentSuggestionProducer

    @Test
    fun `produces returns empty map when no cart products exist`() {
        val cartProducts = mapOf<Token<PRODUCT>, CartProductForCartRetrieval>()

        every {
            listingQualitySuggestionFetcherStub.getSuggestions(
                productTokens = listOf(),
                suggestionTypes = ContentSuggestionType.Tile,
            )
        } returns mapOf()

        assertThat(productContentSuggestionProducer.produces(cartProducts)).isEmpty()
    }

    @Test
    fun `produces returns single suggested image when one cart product exists`() {
        val productToken = Token.generate<PRODUCT>()
        val cartProduct = CartProductForCartRetrievalFixture.create(token = productToken)
        val cartProducts = mapOf(productToken to cartProduct)
        val expectedImage = Image(url = "https://example.com/image1.jpg")
        val expectedSuggestion = ProductContentSuggestion(
            productToken = productToken,
            productHeroImage = expectedImage,
            supplement = ProductContentSuggestion.Supplement(optionCount = 1),
        )
        val expectedResult = mapOf(productToken to expectedSuggestion)

        every {
            listingQualitySuggestionFetcherStub.getSuggestions(
                productTokens = listOf(productToken),
                suggestionTypes = ContentSuggestionType.Tile,
            )
        } returns expectedResult

        val result = productContentSuggestionProducer.produces(cartProducts)

        assertThat(result).containsExactly(productToken to expectedSuggestion)
    }

    @Test
    fun `produces returns multiple suggested images when multiple cart products exist`() {
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val cartProduct1 = CartProductForCartRetrievalFixture.create(token = productToken1)
        val cartProduct2 = CartProductForCartRetrievalFixture.create(token = productToken2)
        val cartProducts = mapOf(
            productToken1 to cartProduct1,
            productToken2 to cartProduct2,
        )
        val expectedImage1 = Image(url = "https://example.com/image1.jpg")
        val expectedImage2 = Image(url = "https://example.com/image2.jpg")
        val expectedSuggestion1 = ProductContentSuggestion(
            productToken = productToken1,
            productHeroImage = expectedImage1,
            supplement = ProductContentSuggestion.Supplement(optionCount = 1),
        )
        val expectedSuggestion2 = ProductContentSuggestion(
            productToken = productToken2,
            productHeroImage = expectedImage2,
            supplement = ProductContentSuggestion.Supplement(optionCount = 1),
        )
        val expectedResult = mapOf(
            productToken1 to expectedSuggestion1,
            productToken2 to expectedSuggestion2,
        )

        every {
            listingQualitySuggestionFetcherStub.getSuggestions(
                productTokens = listOf(productToken1, productToken2),
                suggestionTypes = ContentSuggestionType.Tile,
            )
        } returns expectedResult

        assertThat(productContentSuggestionProducer.produces(cartProducts)).containsExactly(
            productToken1 to expectedSuggestion1,
            productToken2 to expectedSuggestion2,
        )
    }

    @Test
    fun `produces returns partial results when some products have no suggested images`() {
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val cartProducts = mapOf(
            productToken1 to CartProductForCartRetrievalFixture.create(token = productToken1),
            productToken2 to CartProductForCartRetrievalFixture.create(token = productToken2),
        )
        val expectedImage1 = Image(url = "https://example.com/image1.jpg")
        // Only product1 has a suggested image
        val expectedSuggestion1 = ProductContentSuggestion(
            productToken = productToken1,
            productHeroImage = expectedImage1,
            supplement = ProductContentSuggestion.Supplement(optionCount = 1),
        )
        val expectedResult = mapOf(productToken1 to expectedSuggestion1)

        every {
            listingQualitySuggestionFetcherStub.getSuggestions(
                productTokens = listOf(productToken1, productToken2),
                suggestionTypes = ContentSuggestionType.Tile,
            )
        } returns expectedResult

        val result = productContentSuggestionProducer.produces(cartProducts)

        assertThat(result).containsExactly(productToken1 to expectedSuggestion1)
    }
}
