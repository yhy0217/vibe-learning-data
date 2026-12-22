package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationCreationOutcome
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationGenerator
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.REAL_TIME
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class DescriptionRecommendationServiceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var descriptionRecommendationService: DescriptionRecommendationService

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `persists localized description and its locale when a localized recommendation is present`() {
        val productToken = createProduct(localeKey = LocaleKey.GERMAN)

        val outcome = descriptionRecommendationService.createForDescription(
            productToken = productToken,
            recommendedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                englishCanonicalDescription = "Better description",
                localizedDescription = "Bessere Beschreibung",
            ),
            creationSource = REAL_TIME,
        )

        val recommendationToken =
            (outcome as DescriptionRecommendationCreationOutcome.CREATED).recommendationToken
        val descriptionRecommendation = findDescriptionRecommendation(recommendationToken)
        assertThat(descriptionRecommendation.recommendedDescription).isEqualTo("Bessere Beschreibung")
        assertThat(descriptionRecommendation.localeKey).isEqualTo(LocaleKey.GERMAN)
    }

    @Test
    fun `persists english canonical description and english locale when no localized recommendation is present`() {
        val productToken = createProduct(localeKey = LocaleKey.GERMAN)

        val outcome = descriptionRecommendationService.createForDescription(
            productToken = productToken,
            recommendedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                englishCanonicalDescription = "Better description",
            ),
            creationSource = REAL_TIME,
        )

        val recommendationToken =
            (outcome as DescriptionRecommendationCreationOutcome.CREATED).recommendationToken
        val descriptionRecommendation = findDescriptionRecommendation(recommendationToken)
        assertThat(descriptionRecommendation.recommendedDescription).isEqualTo("Better description")
        assertThat(descriptionRecommendation.localeKey).isEqualTo(LocaleKey.ENGLISH)
    }

    @Test
    fun `applyRecommendation uses stored localeKey from recommendation when applying localized description`() {
        val productToken = createProduct(localeKey = LocaleKey.GERMAN)
        val originalDescription = getProductDescription(productToken)

        val outcome = descriptionRecommendationService.createForDescription(
            productToken = productToken,
            recommendedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                englishCanonicalDescription = "Better description",
                localizedDescription = "Bessere Beschreibung",
            ),
            creationSource = REAL_TIME,
        )

        val recommendationToken =
            (outcome as DescriptionRecommendationCreationOutcome.CREATED).recommendationToken

        val descriptionRecommendation = findDescriptionRecommendation(recommendationToken)
        assertThat(descriptionRecommendation.localeKey).isEqualTo(LocaleKey.GERMAN)
        assertThat(descriptionRecommendation.recommendedDescription).isEqualTo("Bessere Beschreibung")

        descriptionRecommendationService.applyRecommendation(productToken, recommendationToken)

        val appliedRecommendation = transactor.callReplicaReadOnly { session ->
            ProductListingQualityRecommendationQueries.findByToken(session, recommendationToken)
        }
        assertThat(appliedRecommendation.state).isEqualTo(ProductListingQualityRecommendationState.APPLIED)

        val updatedDescription = getProductDescription(productToken)
        assertThat(updatedDescription).isEqualTo("Bessere Beschreibung")
        assertThat(updatedDescription).isNotEqualTo(originalDescription)
    }

    @Test
    fun `applyRecommendation falls back to brand default locale when recommendation has null localeKey`() {
        val productToken = createProduct(localeKey = LocaleKey.ENGLISH)

        val outcome = descriptionRecommendationService.createForDescription(
            productToken = productToken,
            recommendedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                englishCanonicalDescription = "Better description",
            ),
            creationSource = REAL_TIME,
        )

        val recommendationToken =
            (outcome as DescriptionRecommendationCreationOutcome.CREATED).recommendationToken

        descriptionRecommendationService.applyRecommendation(productToken, recommendationToken)

        val appliedRecommendation = transactor.callReplicaReadOnly { session ->
            ProductListingQualityRecommendationQueries.findByToken(session, recommendationToken)
        }
        assertThat(appliedRecommendation.state).isEqualTo(ProductListingQualityRecommendationState.APPLIED)

        val updatedDescription = getProductDescription(productToken)
        assertThat(updatedDescription).isEqualTo("Better description")
    }

    private fun createProduct(localeKey: LocaleKey): Token<PRODUCT> {
        val brand: BrandEvent = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setLocaleKey(localeKey)
            .setDescription("A test product description")
            .build(brand)
        return product.token!!.toToken()
    }

    private fun findDescriptionRecommendation(
        recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    ) = transactor.callReplicaReadOnly { session ->
        requireNotNull(
            ProductListingQualityRecommendationQueries
                .findByToken(session, recommendationToken)
                .descriptionRecommendation,
        )
    }

    private fun getProductDescription(productToken: Token<PRODUCT>): String? {
        return transactor.callReplicaReadOnly { session ->
            ProductQueries.findByToken(session, productToken).description
        }
    }
}
