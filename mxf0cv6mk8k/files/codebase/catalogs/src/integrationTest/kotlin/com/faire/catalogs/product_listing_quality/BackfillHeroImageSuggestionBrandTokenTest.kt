package com.faire.catalogs.product_listing_quality

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.CatalogsImageFactory
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.backfill.BackfillHeroImageSuggestionBrandToken
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageUpdater
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.APPLIED
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class BackfillHeroImageSuggestionBrandTokenTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var catalogsImageFactory: CatalogsImageFactory

    @Inject
    private lateinit var imageUpdater: ImageUpdater

    @Inject
    private lateinit var heroImageSuggestionsManager: HeroImageSuggestionsManager

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var heroImageToken: Token<IMAGE>
    private lateinit var productImage1Token: Token<IMAGE>
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandToken = brand.token
        product = productBuilderProvider.get().build(brand)
        productToken = product.token!!.toToken()
        brandUser = brandUserTesterFactory.signUp(brand)

        val imagesToCreate = listOf(
            Image(
                width = 1024,
                height = 768,
                tags = listOf("hero"),
                type = Image.Type.HERO,
                sequence = 1,
                url = "http://test.test/hero.jpg",
            ),
            Image(
                width = 1024,
                height = 768,
                tags = listOf("product"),
                type = Image.Type.PRODUCT,
                sequence = 2,
                url = "http://test.test/product1.jpg",
            ),
        )

        val images = catalogsImageFactory.createImages(
            images = imagesToCreate,
            ownerUserToken = brandUser.getOwnerToken(),
        )

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            imageUpdater.updateInSession(
                session,
                dbProduct,
                images,
                brandUser.getOwnerToken(),
            )
        }

        heroImageToken = images[0].token!!.toToken()
        productImage1Token = images[1].token!!.toToken()
    }

    @Test
    fun `backfills brand_token for ACTIVE suggestion with null stored brand token`() {
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        nullOutBrandToken(productToken)

        backfila.runBackfill<BackfillHeroImageSuggestionBrandToken>(dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries
                .findActiveByProductToken(session, productToken)
                .single()
            assertThat(suggestion.state).isEqualTo(ACTIVE)
            assertThat(suggestion.storedBrandToken).isEqualTo(brandToken)
        }
    }

    @Test
    fun `backfills brand_token for APPLIED suggestion with null stored brand token`() {
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.V4,
            shouldAutoApplySuggestion = true,
        )

        nullOutBrandToken(productToken)

        backfila.runBackfill<BackfillHeroImageSuggestionBrandToken>(dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries
                .findByProductToken(session, productToken)
                .single()
            assertThat(suggestion.state).isEqualTo(APPLIED)
            assertThat(suggestion.storedBrandToken).isEqualTo(brandToken)
        }
    }

    @Test
    fun `skips suggestions that already have brand_token set`() {
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        backfila.runBackfill<BackfillHeroImageSuggestionBrandToken>(dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries
                .findActiveByProductToken(session, productToken)
                .single()
            assertThat(suggestion.storedBrandToken).isEqualTo(brandToken)
        }
    }

    @Test
    fun `dry run does not modify suggestions`() {
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        nullOutBrandToken(productToken)

        backfila.runBackfill<BackfillHeroImageSuggestionBrandToken>(dryRun = true)

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries
                .findActiveByProductToken(session, productToken)
                .single()
            assertThat(suggestion.storedBrandToken).isNull()
        }
    }

    private fun nullOutBrandToken(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries
                .findByProductToken(session, productToken)
            for (suggestion in suggestions) {
                session.hibernateSession()
                    .createNativeQuery(
                        "UPDATE listing_quality_hero_image_suggestions SET brand_token = NULL WHERE id = :id",
                    )
                    .setParameter("id", suggestion.id.id)
                    .executeUpdate()
            }
        }
    }
}
