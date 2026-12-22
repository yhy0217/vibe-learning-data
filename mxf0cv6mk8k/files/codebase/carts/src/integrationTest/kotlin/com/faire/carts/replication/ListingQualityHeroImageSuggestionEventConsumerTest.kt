package com.faire.carts.replication

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class ListingQualityHeroImageSuggestionEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var suggestedHeroImageV1: Image
    private lateinit var suggestedHeroImageV2: Image
    private lateinit var currentImage: Image

    @BeforeEach
    fun setup() {
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        currentImage = Image(
            Token.generate<IMAGE>().id,
            width = 1024,
            height = 768,
            tags = listOf("big", "warm"),
            type = Image.Type.HERO,
            sequence = 1,
            url = "http://test.test/test0",
        )
        suggestedHeroImageV1 = Image(
            Token.generate<IMAGE>().id,
            width = 1024,
            height = 768,
            tags = listOf("big", "warm"),
            type = Image.Type.PRODUCT,
            sequence = 1,
            url = "http://test.test/test1",
        )
        suggestedHeroImageV2 = Image(
            Token.generate<IMAGE>().id,
            width = 1024,
            height = 768,
            tags = listOf("bigger", "warmer"),
            type = Image.Type.PRODUCT,
            sequence = 1,
            url = "http://test.test/test2",
        )
    }

    @Test
    fun `consumption works as expected`() {
        // Given
        val currentImageToken = currentImage.token!!.toToken<IMAGE>()

        // When
        testSetupHelper.createHeroImageSuggestion(
            productToken = product.token,
            currentImageToken = currentImageToken,
            suggestedImage = suggestedHeroImageV1,
            modelVersion = ModelVersion.V1,
            brandToken = brand.token,
        )
        testSetupHelper.createHeroImageSuggestion(
            productToken = product.token,
            currentImageToken = currentImageToken,
            suggestedImage = suggestedHeroImageV2,
            modelVersion = ModelVersion.V2,
            brandToken = brand.token,
        )

        // Then
        transactor.callReplicaReadOnly { session ->
            val dbHeroImageSuggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, product.token)
            assertThat(dbHeroImageSuggestions).hasSize(2)
            with(dbHeroImageSuggestions.single { it.modelVersion == ModelVersion.V1 }) {
                assertThat(productToken).isEqualTo(product.token)
                assertThat(suggestedImageToken).isEqualTo(suggestedHeroImageV1.token!!.toToken<IMAGE>())
                assertThat(currentImageToken).isEqualTo(currentImageToken)
                assertThat(suggestedImage).isNotNull()
                assertThat(modelVersion).isEqualTo(ModelVersion.V1)
            }
            with(dbHeroImageSuggestions.single { it.modelVersion == ModelVersion.V2 }) {
                assertThat(productToken).isEqualTo(product.token)
                assertThat(suggestedImageToken).isEqualTo(suggestedHeroImageV2.token!!.toToken<IMAGE>())
                assertThat(currentImageToken).isEqualTo(currentImageToken)
                assertThat(suggestedImage).isNotNull()
                assertThat(modelVersion).isEqualTo(ModelVersion.V2)
            }
        }
    }

    @Test
    fun `deleting APPLIED hero image suggestions works as expected`() {
        // Given
        val currentImageToken = currentImage.token!!.toToken<IMAGE>()
        testSetupHelper.createHeroImageSuggestion(
            productToken = product.token,
            currentImageToken = currentImageToken,
            suggestedImage = suggestedHeroImageV1,
            modelVersion = ModelVersion.V1,
            brandToken = brand.token,
        )
        testSetupHelper.createHeroImageSuggestion(
            productToken = product.token,
            currentImageToken = currentImageToken,
            suggestedImage = suggestedHeroImageV2,
            modelVersion = ModelVersion.V2,
            brandToken = brand.token,
        )

        // When
        testSetupHelper.updateHeroImageSuggestion(product.token, ModelVersion.V2) { event ->
            event.copy(state = ListingQualityHeroImageSuggestionState.APPLIED)
        }

        // Then
        transactor.callReplicaReadOnly { session ->
            val dbHeroImageSuggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, product.token)
            with(dbHeroImageSuggestions.single()) {
                assertThat(modelVersion).isEqualTo(ModelVersion.V1)
                assertThat(suggestedImageToken).isEqualTo(suggestedHeroImageV1.token!!.toToken<IMAGE>())
            }
        }
    }

    @Test
    fun `deleting STALE hero image suggestions works as expected`() {
        // Given
        val currentImageToken = currentImage.token!!.toToken<IMAGE>()
        testSetupHelper.createHeroImageSuggestion(
            productToken = product.token,
            currentImageToken = currentImageToken,
            suggestedImage = suggestedHeroImageV1,
            modelVersion = ModelVersion.V1,
            brandToken = brand.token,
        )
        testSetupHelper.createHeroImageSuggestion(
            productToken = product.token,
            currentImageToken = currentImageToken,
            suggestedImage = suggestedHeroImageV2,
            modelVersion = ModelVersion.V2,
            brandToken = brand.token,
        )

        // When
        testSetupHelper.updateHeroImageSuggestion(product.token, ModelVersion.V2) { event ->
            event.copy(state = ListingQualityHeroImageSuggestionState.STALE)
        }

        // Then
        transactor.callReplicaReadOnly { session ->
            val dbHeroImageSuggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, product.token)
            with(dbHeroImageSuggestions.single()) {
                assertThat(modelVersion).isEqualTo(ModelVersion.V1)
                assertThat(suggestedImageToken).isEqualTo(suggestedHeroImageV1.token!!.toToken<IMAGE>())
            }
        }
    }
}
