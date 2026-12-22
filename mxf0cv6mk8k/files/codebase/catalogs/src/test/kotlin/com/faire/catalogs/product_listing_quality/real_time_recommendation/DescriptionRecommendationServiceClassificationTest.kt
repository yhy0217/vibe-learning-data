package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.category_tree.createTestCategoryInfo
import com.faire.catalogs.category_tree.service.C1ToLeafCategoryInfo
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.BrandView
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.CategoryInfo
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationEligibilityChecker
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationGenerationOutcome
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationGenerator
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationProductViewLoader
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationService
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.ProductFetchResult
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.ProductView
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.NoopGlobalLock
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.ERROR_FAILED_RELOCALIZATION
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_FAILED_FORMAT_CHECK
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DescriptionRecommendationServiceClassificationTest {
    private val productViewLoader = mockk<DescriptionRecommendationProductViewLoader>()
    private val eligibilityChecker = mockk<DescriptionRecommendationEligibilityChecker>()
    private val recommendationGenerator = mockk<DescriptionRecommendationGenerator>()

    private val service = DescriptionRecommendationService(
        transactor = mockk(relaxed = true),
        productViewLoader = productViewLoader,
        eligibilityChecker = eligibilityChecker,
        recommendationGenerator = recommendationGenerator,
        inSessionProductUpdater = mockk(relaxed = true),
        brandCatalogLocaleKeyProvider = mockk(relaxed = true),
        dynamoLocalizableWireAdapterFactory = mockk(relaxed = true),
        globalLock = NoopGlobalLock(),
    )

    @Test
    fun `failed format check is ineligible (skipped), not an error (retried)`() {
        assertThat(outcomeFor(DescriptionRecommendationGenerator.Result.FormatCheckFailed))
            .isEqualTo(DescriptionRecommendationGenerationOutcome.INELIGIBLE(INELIGIBLE_FAILED_FORMAT_CHECK))
    }

    @Test
    fun `relocalization failure remains an error (retried)`() {
        assertThat(outcomeFor(DescriptionRecommendationGenerator.Result.RelocalizationFailed))
            .isEqualTo(DescriptionRecommendationGenerationOutcome.ERROR(ERROR_FAILED_RELOCALIZATION))
    }

    private fun outcomeFor(
        generatorResult: DescriptionRecommendationGenerator.Result,
    ): DescriptionRecommendationGenerationOutcome {
        val productToken = Token.generate<PRODUCT>()
        val productView = buildProductView(productToken)
        every { productViewLoader.load(productToken) } returns ProductFetchResult.Found(productView)
        every { eligibilityChecker.checkEligibility(productView) } returns null
        every { recommendationGenerator.generate(productView) } returns generatorResult
        return service.generatedRecommendation(productToken)
    }

    private fun buildProductView(productToken: Token<PRODUCT>): ProductView {
        val categories = C1ToLeafCategoryInfo.createTestCategoryInfo("C1", "C2", "C3")
        return ProductView(
            token = productToken,
            name = "Some Product",
            description = "Short.",
            brand = BrandView(
                token = Token.generate<BRAND>(),
                name = "Some Brand",
                description = "A brand.",
                categories = categories,
                isHandMade = false,
                isWomenOwned = false,
            ),
            attributes = mapOf(),
            images = listOf(),
            taxonomyType = Token.generate<TAXONOMY_TYPE>(),
            taxonomyTypeName = "Type",
            categoryInfo = CategoryInfo(categories = categories, taxonomyPathIdentifier = "1.2.3"),
            hasExistingDescriptionRecommendation = false,
            localeKey = LocaleKey.ENGLISH,
        )
    }
}
