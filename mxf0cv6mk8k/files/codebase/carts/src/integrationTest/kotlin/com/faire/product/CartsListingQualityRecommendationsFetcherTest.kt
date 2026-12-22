package com.faire.product

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbImage
import com.faire.carts.persistence.DbImageTable
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion.V1
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val RECOMMENDED_TITLE = "recommended title"
private const val OVERRIDE_TITLE = "override title"
private const val REPLACED_TITLE = "replaced title"
private const val RECOMMENDED_DESCRIPTION = "recommended description"
private const val OVERRIDE_DESCRIPTION = "override description"
private const val REPLACED_DESCRIPTION = "replaced description"
private val RECOMMENDED_IMAGE_TOKEN = "i_recommended".toToken<IMAGE>()
private val OVERRIDE_IMAGE_TOKEN = "i_override".toToken<IMAGE>()
private val REPLACED_IMAGE_TOKEN = "i_replaced".toToken<IMAGE>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsListingQualityRecommendationsFetcherTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var recommendationsFetcher: CartsListingQualityRecommendationsFetcher

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent

    @BeforeEach
    fun setup() {
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        createImage(RECOMMENDED_IMAGE_TOKEN)
        createImage(OVERRIDE_IMAGE_TOKEN)
        createImage(REPLACED_IMAGE_TOKEN)
    }

    @Test
    fun `successfully loads applied contents for title description`() {
        testSetupHelper.createListingQualityRecommendationTitleDescription(
            productToken = product.token,
            brandToken = brand.token,
            state = ProductListingQualityRecommendationState.APPLIED,
            recommendedTitle = RECOMMENDED_TITLE,
            overrideTitle = OVERRIDE_TITLE,
            replacedTitle = REPLACED_TITLE,
            titleRecommendationModelVersion = V1,
            titleApplicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED,
            recommendedDescription = RECOMMENDED_DESCRIPTION,
            overrideDescription = OVERRIDE_DESCRIPTION,
            replacedDescription = REPLACED_DESCRIPTION,
            descriptionApplicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED,
        )

        val titleDescriptionReplacedContentMap = recommendationsFetcher.getListingQualityRecommendationsReplacedContent(
            setOf(product.token),
        )
        with(titleDescriptionReplacedContentMap.getValue(product.token)) {
            assertThat(productTitle).isEqualTo(REPLACED_TITLE)
            assertThat(productDescription).isEqualTo(REPLACED_DESCRIPTION)
            assertThat(productHeroImage).isNull()
        }
    }

    @Test
    fun `successfully loads applied contents for hero image`() {
        testSetupHelper.createListingQualityRecommendationHeroImage(
            productToken = product.token,
            brandToken = brand.token,
            state = ProductListingQualityRecommendationState.APPLIED,
            recommendedImageToken = RECOMMENDED_IMAGE_TOKEN,
            overrideImageToken = OVERRIDE_IMAGE_TOKEN,
            replacedImageToken = REPLACED_IMAGE_TOKEN,
            applicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED,

        )

        val titleDescriptionReplacedContentMap = recommendationsFetcher.getListingQualityRecommendationsReplacedContent(
            setOf(product.token),
        )
        with(titleDescriptionReplacedContentMap.getValue(product.token)) {
            assertThat(productTitle).isNull()
            assertThat(productDescription).isNull()
            assertThat(productHeroImage!!.token).isEqualTo(REPLACED_IMAGE_TOKEN.id)
        }

        // delete all images
        transactor.callPrimary { session ->
            val images = session.withoutIndexChecking {
                createYawnCriteria(DbImageTable).list()
            }
            images.map { session.delete(it) }
        }

        // no exception thrown
        assertThat(recommendationsFetcher.getListingQualityRecommendationsReplacedContent(setOf(product.token))).isEmpty()
    }

    @Test
    fun `successfully loads applied contents for both title description and hero image`() {
        testSetupHelper.createListingQualityRecommendationHeroImage(
            productToken = product.token,
            brandToken = brand.token,
            state = ProductListingQualityRecommendationState.APPLIED,
            recommendedImageToken = RECOMMENDED_IMAGE_TOKEN,
            overrideImageToken = OVERRIDE_IMAGE_TOKEN,
            replacedImageToken = REPLACED_IMAGE_TOKEN,
            applicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED,
        )

        testSetupHelper.createListingQualityRecommendationTitleDescription(
            productToken = product.token,
            brandToken = brand.token,
            state = ProductListingQualityRecommendationState.APPLIED,
            recommendedTitle = RECOMMENDED_TITLE,
            overrideTitle = OVERRIDE_TITLE,
            replacedTitle = REPLACED_TITLE,
            titleRecommendationModelVersion = V1,
            titleApplicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED,
            recommendedDescription = RECOMMENDED_DESCRIPTION,
            overrideDescription = OVERRIDE_DESCRIPTION,
            replacedDescription = REPLACED_DESCRIPTION,
            descriptionApplicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED,
        )
        val titleDescriptionReplacedContentMap = recommendationsFetcher.getListingQualityRecommendationsReplacedContent(
            setOf(product.token),
        )
        with(titleDescriptionReplacedContentMap.getValue(product.token)) {
            assertThat(productTitle).isEqualTo(REPLACED_TITLE)
            assertThat(productDescription).isEqualTo(REPLACED_DESCRIPTION)
            assertThat(productHeroImage!!.token).isEqualTo(REPLACED_IMAGE_TOKEN.id)
        }
    }

    private fun createImage(token: Token<IMAGE>) {
        val image = Image(
            token = token.id,
            width = 1024,
            height = 768,
            tags = listOf("big", "warm"),
            type = Image.Type.PRODUCT,
            sequence = 1,
            url = "http://test.test/${token.id}",
        )

        transactor.callPrimary { session ->
            DbImage.Factory.maybeCreate(
                session = session,
                image = image,
            )
        }
    }
}
