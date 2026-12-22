package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.category_tree.createTestCategoryInfo
import com.faire.catalogs.category_tree.service.C1ToLeafCategoryInfo
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.BrandView
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.CategoryInfo
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationEligibilityChecker
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.ProductView
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_BRAND
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_EXISTING_RECOMMENDATION
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_GOOD_DESCRIPTION
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_TAXONOMY_TYPE
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_TITLE_LENGTH
import com.faire.settings.CatalogsListingQualityMigratingSettings.TAXONOMY_TYPES_TO_EXCLUDE_FOR_DESCRIPTION_RECOMMENDATIONS
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val EXCLUDED_TAXONOMY_TYPE = Token.generate<TAXONOMY_TYPE>()
private val PRODUCT_TAXONOMY_TYPE = Token.generate<TAXONOMY_TYPE>()
private const val ELIGIBLE_TITLE = "A nicely descriptive product title"
private const val SHORT_DESCRIPTION = "Too short."

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DescriptionRecommendationEligibilityCheckerTest {
    private val transactor = mockk<Transactor>()
    private val settings = mockk<Settings>()
    private val checker = DescriptionRecommendationEligibilityChecker(transactor, settings)

    @BeforeEach
    fun setup() {
        every { settings.get(TAXONOMY_TYPES_TO_EXCLUDE_FOR_DESCRIPTION_RECOMMENDATIONS) } returns
            setOf(EXCLUDED_TAXONOMY_TYPE)
        every { transactor.callReplicaReadOnly<Boolean>(any()) } returns false
    }

    @Test
    fun `eligible product returns null`() {
        assertThat(checker.checkEligibility(buildProductView())).isNull()
    }

    @Test
    fun `description already long enough is ineligible`() {
        val product = buildProductView(description = "This description is long enough that we treat the product as having a good description already.")
        assertThat(checker.checkEligibility(product)).isEqualTo(INELIGIBLE_GOOD_DESCRIPTION)
    }

    @Test
    fun `existing recommendation is ineligible`() {
        val product = buildProductView(hasExistingDescriptionRecommendation = true)
        assertThat(checker.checkEligibility(product)).isEqualTo(INELIGIBLE_EXISTING_RECOMMENDATION)
    }

    @Test
    fun `short title is ineligible`() {
        val product = buildProductView(name = "short")
        assertThat(checker.checkEligibility(product)).isEqualTo(INELIGIBLE_TITLE_LENGTH)
    }

    @Test
    fun `excluded taxonomy type is ineligible`() {
        val product = buildProductView(taxonomyType = EXCLUDED_TAXONOMY_TYPE)
        assertThat(checker.checkEligibility(product)).isEqualTo(INELIGIBLE_TAXONOMY_TYPE)
    }

    @Test
    fun `brand excluded from description recommendations is ineligible`() {
        every { transactor.callReplicaReadOnly<Boolean>(any()) } returns true
        assertThat(checker.checkEligibility(buildProductView())).isEqualTo(INELIGIBLE_BRAND)
    }

    private fun buildProductView(
        name: String = ELIGIBLE_TITLE,
        description: String = SHORT_DESCRIPTION,
        taxonomyType: Token<TAXONOMY_TYPE> = PRODUCT_TAXONOMY_TYPE,
        hasExistingDescriptionRecommendation: Boolean = false,
    ): ProductView {
        val emptyCategories = C1ToLeafCategoryInfo.createTestCategoryInfo()
        return ProductView(
            token = Token.generate<PRODUCT>(),
            name = name,
            description = description,
            brand = BrandView(
                token = Token.generate<BRAND>(),
                name = "Brand",
                description = "",
                categories = emptyCategories,
                isHandMade = false,
                isWomenOwned = false,
            ),
            attributes = mapOf(),
            images = listOf(),
            taxonomyType = taxonomyType,
            taxonomyTypeName = "Type",
            categoryInfo = CategoryInfo(categories = emptyCategories, taxonomyPathIdentifier = ""),
            hasExistingDescriptionRecommendation = hasExistingDescriptionRecommendation,
            localeKey = LocaleKey.ENGLISH,
        )
    }
}
