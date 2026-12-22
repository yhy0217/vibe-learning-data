package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category_tree.createTestCategoryInfo
import com.faire.catalogs.category_tree.service.C1ToLeafCategoryInfo
import com.faire.catalogs.product_listing_quality.real_time_recommendation.FakeSageMakerReviseRecommendationPromptGeneratorEndpoint.Companion.SYSTEM_PROMPT
import com.faire.catalogs.product_listing_quality.real_time_recommendation.FakeSageMakerReviseRecommendationPromptGeneratorEndpoint.Companion.USER_PROMPT
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationProductInfo
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.SageMakerReviseRecommendationPromptGenerator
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

private const val ENDPOINT_NAME = "product-desc-regeneration"

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class SageMakerReviseRecommendationPromptGeneratorTest {
    @MiskTestModule
    private val module = Modules.combine(TestCatalogsAppModule, TestDescriptionRecommendationModule)

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var sagemakerModel: ModularFakeSagemakerModel

    @Inject
    private lateinit var reviseRecommendationPromptGenerator: SageMakerReviseRecommendationPromptGenerator

    private val productInfo = DescriptionRecommendationProductInfo(
        productToken = "p_product_token_1".toToken(),
        name = "original_name_1",
        description = "original_description_1",
        taxonomyTypeName = "taxonomy_type_name_1",
        c1ToLeafCategoryInfo = C1ToLeafCategoryInfo.createTestCategoryInfo("c1", "c2", "c3_category_info_1"),
        taxonomyPathIdentifiers = "taxonomy_path_identifiers_1",
        attributes = listOf("attribute_a", "attribute_b"),
        imageUrls = listOf("image_url_a", "image_url_b"),
    )

    @Test
    fun `the JSON output is parsed as intended`() {
        val response = reviseRecommendationPromptGenerator.generatePrompts(
            brandName = "brand_name",
            brandDescription = "brand_description",
            productInfo = productInfo,
            recommendedDescription = "ai_recommended_description_1",
            hallucinationKeywords = listOf("hallucinated_keyword_1", "hallucinated_keyword_2"),
        )
        assertThat(response.systemPrompt).isEqualTo(SYSTEM_PROMPT)
        assertThat(response.assistantPrompt).isEqualTo("ai_recommended_description_1")
        assertThat(response.userPrompt).isEqualTo(USER_PROMPT)
    }

    @Test
    fun `the JSON input is generated as intended`() {
        reviseRecommendationPromptGenerator.generatePrompts(
            brandName = "brand_name",
            brandDescription = "brand_description",
            productInfo = productInfo,
            recommendedDescription = "ai_recommended_description_1",
            hallucinationKeywords = listOf("hallucinated_keyword_1", "hallucinated_keyword_2"),
        )

        val gsonInstance = gson.newBuilder().disableHtmlEscaping().create()
        val normalizedExpectedInput = gsonInstance.toJson(gsonInstance.fromJson(EXPECTED_INPUT))
        // To validate the input JSON, we use a spy on the sagemakerModel:
        assertThat(sagemakerModel.getEndpointCalls(ENDPOINT_NAME).single())
            .isEqualTo(normalizedExpectedInput)
    }
}

private val EXPECTED_INPUT = """
{
  "brand_name": "brand_name",
  "brand_description": "brand_description",
  
  "products": [
    [
      "p_product_token_1",
      "description_auto_regenerate",
      "V1.0",
      "original_name_1",
      "original_description_1",
      "ai_recommended_description_1", 
      "taxonomy_type_name_1",
      ["attribute_a", "attribute_b"],
      ["image_url_a", "image_url_b"], 
      ["hallucinated_keyword_1", "hallucinated_keyword_2"] 
    ]
  ]
}
""".trimIndent()
