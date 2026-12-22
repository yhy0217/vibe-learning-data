package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category_tree.createTestCategoryInfo
import com.faire.catalogs.category_tree.service.C1ToLeafCategoryInfo
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationProductInfo
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.SageMakerHallucinationValidationPromptGenerator
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.SageMakerHallucinationValidationPromptGenerator.ProductAndHallucinationKeywords
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class SageMakerHallucinationValidationPromptGeneratorTest {
    @MiskTestModule
    private val module = Modules.combine(TestCatalogsAppModule, TestDescriptionRecommendationModule)

    @Inject
    private lateinit var hallucinationPromptGenerator: SageMakerHallucinationValidationPromptGenerator

    private val productInfo = DescriptionRecommendationProductInfo(
        productToken = "p_product_token_1".toToken(),
        name = "name_1",
        description = "description_1",
        taxonomyTypeName = "taxonomy_type_name_1",
        c1ToLeafCategoryInfo = C1ToLeafCategoryInfo.createTestCategoryInfo("c1", "c2", "c3_category_info_1"),
        taxonomyPathIdentifiers = "taxonomy_path_identifiers_1",
        attributes = listOf("attribute_a", "attribute_b"),
        imageUrls = listOf("image_url_a", "image_url_b"),
    )

    private val productInfo2 = DescriptionRecommendationProductInfo(
        productToken = "p_product_token_2".toToken(),
        name = "name_2",
        description = "description_2",
        taxonomyTypeName = "taxonomy_type_name_2",
        c1ToLeafCategoryInfo = C1ToLeafCategoryInfo.createTestCategoryInfo("c1", "c2", "c3_category_info_2"),
        taxonomyPathIdentifiers = "taxonomy_path_identifiers_2",
        attributes = listOf("attribute_a", "attribute_b"),
        imageUrls = listOf("image_url_a", "image_url_b"),
    )

    @Test
    fun `test that the JSON output is parsed as intended`() {
        // This uses the special token to test with a response that came from the real SageMaker endpoint.
        val specialToken =
            FakeSageMakerHallucinationValidationPromptGeneratorEndpoint.SPECIAL_TOKEN_FOR_REAL_OUTPUT.toToken<PRODUCT>()
        val productInfoWithSpecialToken = productInfo.copy(productToken = specialToken)
        val response = hallucinationPromptGenerator.generatePrompts(
            brandName = "brand name",
            brandDescription = "brand description",
            products = listOf(
                ProductAndHallucinationKeywords(
                    productInfo = productInfoWithSpecialToken,
                    hallucinationKeywords = listOf("hallucinated_keyword"),
                ),
            ),
        )
        assertThat(response).hasSize(1)
        assertThat(response.keys.single()).isEqualTo(specialToken)
        assertThat(response.values.single()).hasSize(1)
        assertThat(response.values.single().single().keyword).isEqualTo("hallucinated_keyword")
        assertThat(response.values.single().single().systemPrompt)
            .isEqualTo(FakeSageMakerHallucinationValidationPromptGeneratorEndpoint.REAL_SYSTEM_PROMPT)
        assertThat(response.values.single().single().userPrompt)
            .isEqualTo(FakeSageMakerHallucinationValidationPromptGeneratorEndpoint.REAL_USER_PROMPT)
    }

    @Test
    fun `test that multiple hallucination keywords are handled correctly`() {
        val response = hallucinationPromptGenerator.generatePrompts(
            brandName = "brand name",
            brandDescription = "brand description",
            products = listOf(
                ProductAndHallucinationKeywords(
                    productInfo = productInfo,
                    hallucinationKeywords = listOf("one", "two", "three"),
                ),
                ProductAndHallucinationKeywords(
                    productInfo = productInfo2,
                    hallucinationKeywords = listOf("keyword"),
                ),
            ),
        )

        assertThat(response).hasSize(2)
        assertThat(response.keys).containsExactlyInAnyOrder(productInfo.productToken, productInfo2.productToken)
        assertThat(response[productInfo.productToken]).hasSize(3)
        assertThat(response.getValue(productInfo.productToken).map { it.keyword })
            .containsExactlyInAnyOrder("one", "two", "three")
        assertThat(response.getValue(productInfo2.productToken).map { it.keyword }).containsExactlyInAnyOrder("keyword")
    }
}
