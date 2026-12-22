package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category_tree.createTestCategoryInfo
import com.faire.catalogs.category_tree.service.C1ToLeafCategoryInfo
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.BrandView
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.SageMakerHallucinationChecker
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.SageMakerHallucinationChecker.ProductInfo
import com.faire.common.fromJson
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.machine_learning.sagemaker.ModularFakeSagemakerModel
import com.google.gson.Gson
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class SageMakerHallucinationCheckerTest {
    @MiskTestModule
    private val module = Modules.combine(TestCatalogsAppModule, TestDescriptionRecommendationModule)

    @Inject
    private lateinit var hallucinationChecker: SageMakerHallucinationChecker

    @Inject
    private lateinit var sagemakerEndpoint: ModularFakeSagemakerModel

    @Inject
    private lateinit var gson: Gson

    private val eyewareCategories = C1ToLeafCategoryInfo.createTestCategoryInfo("Women", "Women's Accessories", "Sunglasses & Eyewear")

    private val productInfo = ProductInfo(
        token = "p_product_token".toToken(),
        name = "Mason",
        originalDescription = "Colors: brushed platnum, brushed black. brushed gunmetal 48☐20-140",
        recommendedDescription = "Mason Eyeglasses - Brushed Platinum, Black, and Gunmetal",
        categories = eyewareCategories,
        attributes = listOf(),
    )

    @Test
    fun `test that the JSON output is parsed as intended`() {
        // This uses the special token to test with a response that came from the real SageMaker endpoint.
        val productInfoWithSpecialToken =
            productInfo.copy(token = FakeSageMakerHallucinationCheckerEndpoint.SPECIAL_TOKEN_FOR_REAL_OUTPUT.toToken())
        val response = hallucinationChecker.findPotentialHallucinations(
            brand = BrandView(
                token = "b_brand_token".toToken(),
                name = "brand name",
                description = "brand description",
                categories = eyewareCategories,
                isHandMade = false,
                isWomenOwned = false,
            ),
            productInfo = productInfoWithSpecialToken,
        )
        assertThat(response).containsExactlyElementsOf(FakeSageMakerHallucinationCheckerEndpoint.SPECIAL_HALLUCINATIONS)
    }

    @Test
    fun `test the normal case with no hallucinations`() {
        assertThat(
            hallucinationChecker.findPotentialHallucinations(
                brand = BrandView(
                    token = "b_brand_token".toToken(),
                    name = "brand name",
                    description = "brand description",
                    categories = eyewareCategories,
                    isHandMade = false,
                    isWomenOwned = false,
                ),
                productInfo = productInfo,
            ),
        ).isEmpty()
    }

    @Test
    fun `test with some hallucinations`() {
        val productInfoWithHallucinations = productInfo.copy(
            recommendedDescription = "Mason Eyeglasses - hallucination_1 Platinum, Black, and hallucination_2",
        )
        assertThat(
            hallucinationChecker.findPotentialHallucinations(
                brand = BrandView(
                    token = "b_brand_token".toToken(),
                    name = "brand name",
                    description = "brand description",
                    categories = eyewareCategories,
                    isHandMade = false,
                    isWomenOwned = false,
                ),
                productInfo = productInfoWithHallucinations,
            ),
        ).containsExactlyInAnyOrder("hallucination_1", "hallucination_2")
    }

    @Test
    fun `test that the input is formatted as expected`() {
        val expectedInput = """
      {
        "brand_name": "Framous Brands",
        "brand_description": "The team at Framos began designing and distributing the miCrO shapes line in the 90’S.",
        "brand_category": [
          "Women",
          "Women's Accessories",
          "Sunglasses & Eyewear"
        ],
        "is_hand_made": false,
        "is_women_owned": true,
        "products": [
          [
            "p_product_token",
            "Mason",
            "Colors: brushed platnum, brushed black. brushed gunmetal 48☐20-140",
            "Mason Eyeglasses - Brushed Platinum, Black, and Gunmetal",
            [
              "Women",
              "Women's Accessories",
              "Sunglasses & Eyewear"
            ],
            []
          ]
        ]
      }    
    """
        val gsonNoEscaping = gson.newBuilder().disableHtmlEscaping().create()
        val normalizedExpectedInput = gsonNoEscaping.toJson(gsonNoEscaping.fromJson(expectedInput))

        hallucinationChecker.findPotentialHallucinations(
            brand = BrandView(
                token = "b_brand_token".toToken(),
                name = "Framous Brands",
                description = "The team at Framos began designing and distributing the miCrO shapes line in the 90’S.",
                categories = eyewareCategories,
                isHandMade = false,
                isWomenOwned = true,
            ),
            productInfo = productInfo,
        )

        assertThat(sagemakerEndpoint.getEndpointCalls("product-hallucination-keywords").single())
            .isEqualTo(normalizedExpectedInput)
    }
}
