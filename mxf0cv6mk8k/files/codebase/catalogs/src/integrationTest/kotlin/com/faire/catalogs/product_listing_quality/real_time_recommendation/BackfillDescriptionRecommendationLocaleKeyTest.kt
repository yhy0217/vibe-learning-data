package com.faire.catalogs.product_listing_quality.real_time_recommendation

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendation
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogsListingQualityProductReference.Companion.toCatalogsListingQualityProductReference
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.backfill.BackfillDescriptionRecommendationLocaleKey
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
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class BackfillDescriptionRecommendationLocaleKeyTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `sets localeKey to en_US for rows with a null localeKey`() {
        val recommendationToken = createDescriptionRecommendation(localeKey = null)

        backfila.runBackfill<BackfillDescriptionRecommendationLocaleKey>()

        assertThat(localeKeyOf(recommendationToken)).isEqualTo(LocaleKey.ENGLISH)
    }

    @Test
    fun `leaves rows that already have a localeKey unchanged`() {
        val recommendationToken = createDescriptionRecommendation(localeKey = LocaleKey.GERMAN)

        backfila.runBackfill<BackfillDescriptionRecommendationLocaleKey>()

        assertThat(localeKeyOf(recommendationToken)).isEqualTo(LocaleKey.GERMAN)
    }

    @Test
    fun `dry run does not modify localeKey`() {
        val recommendationToken = createDescriptionRecommendation(localeKey = null)

        backfila.runBackfill<BackfillDescriptionRecommendationLocaleKey>(dryRun = true)

        assertThat(localeKeyOf(recommendationToken)).isNull()
    }

    private fun createDescriptionRecommendation(
        localeKey: LocaleKey?,
    ): Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {
        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get().setDescription("A test product description").build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        return transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            DbCatalogProductListingQualityRecommendation.createDescriptionRecommendation(
                session = session,
                dbProduct = dbProduct.toCatalogsListingQualityProductReference(),
                recommendedDescription = "Better description",
                replacedDescription = null,
                creationSource = REAL_TIME,
                localeKey = localeKey,
            ).token
        }
    }

    private fun localeKeyOf(
        recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    ): LocaleKey? {
        return transactor.callReplicaReadOnly { session ->
            requireNotNull(
                ProductListingQualityRecommendationQueries
                    .findByToken(session, recommendationToken)
                    .descriptionRecommendation,
            ).localeKey
        }
    }
}
