package com.faire.catalogs.product_listing_quality

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationBatchQueries
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.proto.data.Product
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion.V1
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.DESCRIPTION
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.TITLE
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationBatch.ApplicationRule.APPLY_RECOMMENDED
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class CatalogsProductListingQualityRecommendationEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private lateinit var brandWithRecommendations: BrandEvent
    private lateinit var productWithRecommendation: Product
    private lateinit var productWithRecommendationToken: Token<PRODUCT>
    private lateinit var adminUser: AdminUserTester

    @BeforeEach
    fun setup() {
        brandWithRecommendations = brandBuilderProvider.get().build()
        productWithRecommendation = productBuilderProvider.get().build(brandWithRecommendations)
        productWithRecommendationToken = productWithRecommendation.token!!.toToken()
        adminUser = adminUserTesterFactory.create()
    }

    @Test
    fun `event consumption works as expected for title recommendation`() {
        val recommendationToken = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>()
        val recommendedTitle = "Recommended Title"

        // Create and assert a recommendation
        serviceEventFixture.createListingQualityRecommendationForTitle(
            productToken = productWithRecommendationToken,
            brandToken = brandWithRecommendations.token,
            token = recommendationToken,
            recommendedTitle = recommendedTitle,
            modelVersion = V1,
            reviewRequired = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRecommendation = ProductListingQualityRecommendationQueries.findByToken(session, recommendationToken)
            assertThat(dbRecommendation.recommendationType).isEqualTo(TITLE)
            assertThat(dbRecommendation.descriptionRecommendation).isNull()
            assertThat(dbRecommendation.heroImageRecommendation).isNull()
            assertThat(dbRecommendation.reviewRequired).isFalse()
            with(dbRecommendation.titleRecommendation!!) {
                assertThat(this.recommendedTitle).isEqualTo(recommendedTitle)
                assertThat(overrideTitle).isNull()
                assertThat(replacedTitle).isNull()
                assertThat(applicationRule).isNull()
            }
        }

        // Create and assert a recommendation batch
        val batchToken = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH>()
        serviceEventFixture.createListingQualityRecommendationBatch(
            brandToken = brandWithRecommendations.token,
            token = batchToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRecommendationBatch = ProductListingQualityRecommendationBatchQueries.findByToken(session, batchToken)
            with(dbRecommendationBatch) {
                assertThat(brandToken).isEqualTo(brandWithRecommendations.token)
                assertThat(viewedAt).isNull()
                assertThat(appliedAt).isNull()
                assertThat(appliedByBrand).isNull()
                assertThat(applicationRule).isEqualTo(APPLY_RECOMMENDED)
            }
        }

        // Assign recommendation to the batch
        serviceEventFixture.updateListingQualityRecommendation(recommendationToken) { event ->
            event.copy(
                batchToken = batchToken,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRecommendation = ProductListingQualityRecommendationQueries.findByToken(session, recommendationToken)
            assertThat(dbRecommendation.batchToken).isEqualTo(batchToken)
        }

        // Override the recommendation
        val overrideTitle = "Override Title"
        serviceEventFixture.updateListingQualityRecommendation(recommendationToken) { event ->
            event.copy(
                titleRecommendation = ProductListingQualityRecommendationEvent.TitleRecommendation(
                    modelVersion = V1,
                    recommendedTitle = recommendedTitle,
                    overrideTitle = overrideTitle,
                    replacedTitle = null,
                    applicationRule = APPLY_EDITED,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRecommendation = ProductListingQualityRecommendationQueries.findByToken(session, recommendationToken)
            with(dbRecommendation.titleRecommendation!!) {
                assertThat(this.recommendedTitle).isEqualTo(recommendedTitle)
                assertThat(this.overrideTitle).isEqualTo(overrideTitle)
                assertThat(applicationRule).isEqualTo(APPLY_EDITED)
            }
        }
    }

    @Test
    fun `event consumption works as expected for description recommendation`() {
        val recommendationToken = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>()
        val recommendedDescription = "Recommended description"

        // Create and assert a recommendation
        serviceEventFixture.createListingQualityRecommendationForDescription(
            productToken = productWithRecommendationToken,
            brandToken = brandWithRecommendations.token,
            token = recommendationToken,
            recommendedDescription = recommendedDescription,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRecommendation = ProductListingQualityRecommendationQueries.findByToken(session, recommendationToken)
            assertThat(dbRecommendation.recommendationType).isEqualTo(DESCRIPTION)
            assertThat(dbRecommendation.titleRecommendation).isNull()
            assertThat(dbRecommendation.heroImageRecommendation).isNull()
            with(dbRecommendation.descriptionRecommendation!!) {
                assertThat(this.recommendedDescription).isEqualTo(recommendedDescription)
                assertThat(overrideDescription).isNull()
                assertThat(overrideDescription).isNull()
                assertThat(applicationRule).isNull()
            }
        }

        // Create and assert a recommendation batch
        val batchToken = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH>()
        serviceEventFixture.createListingQualityRecommendationBatch(
            brandToken = brandWithRecommendations.token,
            token = batchToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRecommendationBatch = ProductListingQualityRecommendationBatchQueries.findByToken(session, batchToken)
            with(dbRecommendationBatch) {
                assertThat(brandToken).isEqualTo(brandWithRecommendations.token)
                assertThat(viewedAt).isNull()
                assertThat(appliedAt).isNull()
                assertThat(appliedByBrand).isNull()
                assertThat(applicationRule).isEqualTo(APPLY_RECOMMENDED)
            }
        }

        // Assign recommendation to the batch
        serviceEventFixture.updateListingQualityRecommendation(recommendationToken) { event ->
            event.copy(
                batchToken = batchToken,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRecommendation = ProductListingQualityRecommendationQueries.findByToken(session, recommendationToken)
            assertThat(dbRecommendation.batchToken).isEqualTo(batchToken)
        }

        // Override the recommendation
        val overrideDescription = "Override description"
        serviceEventFixture.updateListingQualityRecommendation(recommendationToken) { event ->
            event.copy(
                descriptionRecommendation = ProductListingQualityRecommendationEvent.DescriptionRecommendation(
                    recommendedDescription = recommendedDescription,
                    overrideDescription = overrideDescription,
                    replacedDescription = null,
                    applicationRule = APPLY_EDITED,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRecommendation = ProductListingQualityRecommendationQueries.findByToken(session, recommendationToken)
            with(dbRecommendation.descriptionRecommendation!!) {
                assertThat(this.recommendedDescription).isEqualTo(recommendedDescription)
                assertThat(this.overrideDescription).isEqualTo(overrideDescription)
                assertThat(applicationRule).isEqualTo(APPLY_EDITED)
            }
        }
    }

    @Test
    fun `event consumption works as expected for hero image recommendation`() {
        val recommendationToken = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>()
        val recommendedImageToken = Token.generate<IMAGE>()

        // Create and assert a recommendation
        serviceEventFixture.createListingQualityRecommendationForHeroImage(
            productToken = productWithRecommendationToken,
            brandToken = brandWithRecommendations.token,
            token = recommendationToken,
            recommendedImageToken = recommendedImageToken,
            reviewRequired = false,
            modelVersion = ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion.V1,
            creationSource = ProductListingQualityRecommendationCreationSource.OFFLINE,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRecommendation = ProductListingQualityRecommendationQueries.findByToken(session, recommendationToken)
            assertThat(dbRecommendation.recommendationType).isEqualTo(HERO_IMAGE_AUTO_CROP)
            assertThat(dbRecommendation.titleRecommendation).isNull()
            assertThat(dbRecommendation.descriptionRecommendation).isNull()
            assertThat(dbRecommendation.reviewRequired).isFalse()
            with(dbRecommendation.heroImageRecommendation!!) {
                assertThat(this.recommendedImageToken).isEqualTo(recommendedImageToken)
                assertThat(overrideImageToken).isNull()
                assertThat(replacedImageToken).isNull()
                assertThat(applicationRule).isNull()
                assertThat(modelVersion).isEqualTo(ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion.V1)
            }
        }

        // Create and assert a recommendation batch
        val batchToken = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH>()
        serviceEventFixture.createListingQualityRecommendationBatch(
            brandToken = brandWithRecommendations.token,
            token = batchToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRecommendationBatch = ProductListingQualityRecommendationBatchQueries.findByToken(session, batchToken)
            with(dbRecommendationBatch) {
                assertThat(brandToken).isEqualTo(brandWithRecommendations.token)
                assertThat(viewedAt).isNull()
                assertThat(appliedAt).isNull()
                assertThat(appliedByBrand).isNull()
                assertThat(applicationRule).isEqualTo(APPLY_RECOMMENDED)
            }
        }

        // Assign recommendation to the batch
        serviceEventFixture.updateListingQualityRecommendation(recommendationToken) { event ->
            event.copy(
                batchToken = batchToken,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRecommendation = ProductListingQualityRecommendationQueries.findByToken(session, recommendationToken)
            assertThat(dbRecommendation.batchToken).isEqualTo(batchToken)
        }

        // Override the recommendation
        val overrideImageToken = Token.generate<IMAGE>()
        serviceEventFixture.updateListingQualityRecommendation(recommendationToken) { event ->
            event.copy(
                heroImageRecommendation = ProductListingQualityRecommendationEvent.HeroImageRecommendation(
                    recommendedImageToken = recommendedImageToken,
                    overrideImageToken = overrideImageToken,
                    replacedImageToken = null,
                    applicationRule = APPLY_EDITED,
                    modelVersion = ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion.V3,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRecommendation = ProductListingQualityRecommendationQueries.findByToken(session, recommendationToken)
            with(dbRecommendation.heroImageRecommendation!!) {
                assertThat(this.recommendedImageToken).isEqualTo(recommendedImageToken)
                assertThat(this.overrideImageToken).isEqualTo(overrideImageToken)
                assertThat(applicationRule).isEqualTo(APPLY_EDITED)
                assertThat(modelVersion).isEqualTo(ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion.V3)
            }
        }
    }
}
