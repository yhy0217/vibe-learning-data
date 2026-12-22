package com.faire.catalogs.product_listing_quality

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageEvent
import com.faire.images.createImage
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class CatalogsListingQualityHeroImageSuggestionEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var firstImage: ImageEvent
    private lateinit var secondImage: ImageEvent
    private lateinit var currentImage: ImageEvent

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
        product = productBuilderProvider.get().build(brand)
        productToken = product.token!!.toToken()
        currentImage = serviceEventFixture.createImage(
            Image(
                tokenGenerator.generateToken<IMAGE>(IMAGE).id,
                width = 1024,
                height = 768,
                tags = listOf("big", "warm"),
                type = Image.Type.HERO,
                sequence = 1,
                url = "http://test.test/test0",
            ),
        )
        firstImage = serviceEventFixture.createImage(
            Image(
                tokenGenerator.generateToken<IMAGE>(IMAGE).id,
                width = 1024,
                height = 768,
                tags = listOf("big", "warm"),
                type = Image.Type.PRODUCT,
                sequence = 1,
                url = "http://test.test/test1",
            ),
        )
        secondImage = serviceEventFixture.createImage(
            Image(
                tokenGenerator.generateToken<IMAGE>(IMAGE).id,
                width = 1024,
                height = 768,
                tags = listOf("big", "warm"),
                type = Image.Type.PRODUCT,
                sequence = 1,
                url = "http://test.test/test2",
            ),
        )
    }

    @Test
    fun `consumption works as expected`() {
        serviceEventFixture.createHeroImageSuggestions(
            productToken = productToken,
            currentImageToken = currentImage.token,
            suggestedImage = firstImage.toImage(),
            brandToken = brand.token,
        )
        transactor.callPrimaryReadOnly { session ->
            val dbHeroImageSuggestion =
                ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(session, productToken).single()
            assertThat(dbHeroImageSuggestion.productToken).isEqualTo(productToken)
            assertThat(dbHeroImageSuggestion.suggestedImageToken).isEqualTo(firstImage.token)
            assertThat(dbHeroImageSuggestion.currentImageToken).isEqualTo(currentImage.token)
            assertThat(dbHeroImageSuggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            assertThat(dbHeroImageSuggestion.modelVersion).isEqualTo(HeroImageRecommendation.ModelVersion.V2)
            assertThat(dbHeroImageSuggestion.type).isEqualTo(ListingQualityHeroImageSuggestionType.SWAP)
            assertThat(dbHeroImageSuggestion.brandToken).isEqualTo(brand.token)
        }

        // mark original entity stale
        serviceEventFixture.updateHeroImageSuggestions(productToken) { event ->
            event.copy(state = ListingQualityHeroImageSuggestionState.STALE)
        }
        transactor.callPrimaryReadOnly { session ->
            val dbActiveHeroImageSuggestions =
                ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(session, productToken)
            assertThat(dbActiveHeroImageSuggestions).isEmpty()
        }

        // create new suggestion
        serviceEventFixture.createHeroImageSuggestions(
            productToken = productToken,
            currentImageToken = currentImage.token,
            suggestedImage = secondImage.toImage(),
            brandToken = brand.token,
        )
        transactor.callPrimaryReadOnly { session ->
            val dbHeroImageSuggestion =
                ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(session, productToken).single()
            assertThat(dbHeroImageSuggestion.productToken).isEqualTo(productToken)
            assertThat(dbHeroImageSuggestion.suggestedImageToken).isEqualTo(secondImage.token)
            assertThat(dbHeroImageSuggestion.currentImageToken).isEqualTo(currentImage.token)
            assertThat(dbHeroImageSuggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
        }
    }
}

private fun ImageEvent.toImage(): Image {
    return Image(
        token = token.id,
        width = width,
        height = height,
        sequence = sequence,
        url = url,
        type = type,
        tags = tags.toList(),
    )
}
