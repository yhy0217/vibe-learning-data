package com.faire.layout_compiler.product_tiles.producers

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.SPANISH
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.APPLIED
import com.faire.proto.languages.Language
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion.V1
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val RECOMMENDED_TEXT = "Recommended Text"
private const val REPLACED_TEXT = "Replaced Text"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LayoutProductAutoCapitalizationValuesProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productAutoCapitalizationValuesProducer: LayoutProductAutoCapitalizationValuesProducer

    @Inject
    private lateinit var layoutLocalizedProductDataProducer: LayoutLocalizedProductDataProducer

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.createProductForBrand(brand.token)
        testSetupHelper.createProductLocalizedData(
            SPANISH,
            product.token,
            product.brandToken,
            "name in Spanish",
            description = null,
        )
        testSetupHelper.createProductLocalizedData(
            FRENCH,
            product.token,
            product.brandToken,
            "name in French",
            "description in French",
        )
        productToken = product.token
        retailer = retailerUserTesterFactory.create(language = Language.FRA)
    }

    @Test
    fun `fetcher can return data for a product with a title + description recommendation`() {
        testSetupHelper.createNewListingQualityTitleDescriptionRecommendation(
            productToken = productToken,
            recommendedTitle = RECOMMENDED_TEXT,
            overrideTitle = null,
            replacedTitle = REPLACED_TEXT,
            titleRecommendationModelVersion = V1,
            recommendedDescription = RECOMMENDED_TEXT,
            overrideDescription = null,
            replacedDescription = REPLACED_TEXT,
            applicationRule = APPLY_RECOMMENDED,
            state = APPLIED,
            brandToken = brand.token,
        )

        retailer.inSession {
            val localizedData = layoutLocalizedProductDataProducer.produces(setOf(product.token))
            val autoCapitalizationValueByProduct = productAutoCapitalizationValuesProducer.produces(
                products = listOf(testSetupHelper.getLayoutProduct(product)),
                productLocalizedData = localizedData,
                layoutBrands = listOf(getLayoutBrand(brand)),
                sessionData = sessionDataProvider.get()!!,
            )

            assertThat(autoCapitalizationValueByProduct).hasSize(1)
            val recommendation = autoCapitalizationValueByProduct[productToken]
            assertThat(recommendation!!.name).isEqualTo("name in French")
            assertThat(recommendation.description).isEqualTo("description in French")
        }
    }

    // Create the necessary Brand proto with the necessary fields for the producer
    private fun getLayoutBrand(event: BrandEvent): LayoutBrand {
        return LayoutBrand(
            token = event.token.id,
            name = event.name,
        )
    }
}
