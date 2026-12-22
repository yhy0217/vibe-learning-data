package com.faire.layout.replication

import com.faire.catalogs.product_listing_quality.createHeroImageCropSuggestions
import com.faire.catalogs.product_listing_quality.createHeroImageSuggestions
import com.faire.catalogs.product_listing_quality.updateHeroImageSuggestions
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbLayoutListingQualityHeroImageSuggestion
import com.faire.layout.persistence.DbLayoutListingQualityHeroImageSuggestionTable
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ListingQualityHeroImageSuggestionEventConsumerTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var currentImageToken: Token<IMAGE>
    private lateinit var suggestedImageToken: Token<IMAGE>

    @BeforeEach
    fun setup() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token)
        productToken = product.token

        // Create images for the test
        val currentImage = testSetupHelper.createImage()
        val suggestedImage = testSetupHelper.createImage()
        currentImageToken = currentImage.token!!.toToken()
        suggestedImageToken = suggestedImage.token!!.toToken()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `replicates hero image suggestions`() {
        val suggestedImage = Image(
            token = suggestedImageToken.id,
            url = "https://example.com/suggested.jpg",
        )

        serviceEventFixture.createHeroImageSuggestions(
            productToken = productToken,
            currentImageToken = currentImageToken,
            suggestedImage = suggestedImage,
            modelVersion = ModelVersion.V2,
            brandToken = testSetupHelper.createBrand().token,
        )

        transactor.callReplicaReadOnly { session ->
            val dbSuggestion = findActiveSuggestionByProductToken(session, productToken, ModelVersion.V2)!!
            assertThat(dbSuggestion.productToken).isEqualTo(productToken)
            assertThat(dbSuggestion.suggestedImageToken).isEqualTo(suggestedImageToken)
            assertThat(dbSuggestion.currentImageToken).isEqualTo(currentImageToken)
            assertThat(dbSuggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            assertThat(dbSuggestion.modelVersion).isEqualTo(ModelVersion.V2)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `updates hero image suggestions`() {
        val suggestedImage = Image(
            token = suggestedImageToken.id,
            url = "https://example.com/suggested.jpg",
        )

        serviceEventFixture.createHeroImageSuggestions(
            productToken = productToken,
            currentImageToken = currentImageToken,
            suggestedImage = suggestedImage,
            modelVersion = ModelVersion.V2,
            brandToken = testSetupHelper.createBrand().token,
        )

        transactor.callReplicaReadOnly { session ->
            val dbSuggestion = findActiveSuggestionByProductToken(session, productToken, ModelVersion.V2)!!
            assertThat(dbSuggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
        }

        // Update to APPLIED state - should delete the suggestion
        serviceEventFixture.updateHeroImageSuggestions(
            productToken = productToken,
        ) { event ->
            if (event.modelVersion == ModelVersion.V2) {
                event.copy(state = ListingQualityHeroImageSuggestionState.APPLIED)
            } else {
                event
            }
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(findActiveSuggestionByProductToken(session, productToken, ModelVersion.V2)).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `deletes suggestions when state is STALE or REVERTED`() {
        val suggestedImage = Image(
            token = suggestedImageToken.id,
            url = "https://example.com/suggested.jpg",
        )

        serviceEventFixture.createHeroImageSuggestions(
            productToken = productToken,
            currentImageToken = currentImageToken,
            suggestedImage = suggestedImage,
            modelVersion = ModelVersion.V2,
            brandToken = testSetupHelper.createBrand().token,
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(findActiveSuggestionByProductToken(session, productToken, ModelVersion.V2)).isNotNull()
        }

        // Update to STALE state - should delete
        serviceEventFixture.updateHeroImageSuggestions(
            productToken = productToken,
        ) { event ->
            if (event.modelVersion == ModelVersion.V2) {
                event.copy(state = ListingQualityHeroImageSuggestionState.STALE)
            } else {
                event
            }
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(findActiveSuggestionByProductToken(session, productToken, ModelVersion.V2)).isNull()
        }

        // Recreate and test REVERTED state
        serviceEventFixture.createHeroImageSuggestions(
            productToken = productToken,
            currentImageToken = currentImageToken,
            suggestedImage = suggestedImage,
            modelVersion = ModelVersion.V2,
            brandToken = testSetupHelper.createBrand().token,
        )

        serviceEventFixture.updateHeroImageSuggestions(
            productToken = productToken,
        ) { event ->
            if (event.modelVersion == ModelVersion.V2) {
                event.copy(state = ListingQualityHeroImageSuggestionState.REVERTED)
            } else {
                event
            }
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(findActiveSuggestionByProductToken(session, productToken, ModelVersion.V2)).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `handles multiple model versions for same product`() {
        val suggestedImageV2 = Image(
            token = suggestedImageToken.id,
            url = "https://example.com/suggested-v2.jpg",
        )
        val suggestedImageV3 = Image(
            token = testSetupHelper.createImage().token,
            url = "https://example.com/suggested-v3.jpg",
        )

        val brandToken = testSetupHelper.createBrand().token

        serviceEventFixture.createHeroImageSuggestions(
            productToken = productToken,
            currentImageToken = currentImageToken,
            suggestedImage = suggestedImageV2,
            modelVersion = ModelVersion.V2,
            brandToken = brandToken,
        )

        serviceEventFixture.createHeroImageSuggestions(
            productToken = productToken,
            currentImageToken = currentImageToken,
            suggestedImage = suggestedImageV3,
            modelVersion = ModelVersion.V3,
            brandToken = brandToken,
        )

        transactor.callReplicaReadOnly { session ->
            val v2Suggestion = findActiveSuggestionByProductToken(session, productToken, ModelVersion.V2)!!
            val v3Suggestion = findActiveSuggestionByProductToken(session, productToken, ModelVersion.V3)!!

            assertThat(v2Suggestion.modelVersion).isEqualTo(ModelVersion.V2)
            assertThat(v3Suggestion.modelVersion).isEqualTo(ModelVersion.V3)
            assertThat(v2Suggestion.suggestedImageToken).isNotEqualTo(v3Suggestion.suggestedImageToken)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `bumps the product version when a suggestion rewrites one of its images`() {
        val brand = testSetupHelper.createBrand()
        val productImage = testSetupHelper.createImage(type = Image.Type.PRODUCT, tags = listOf("original_crop"))
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, images = listOf(productImage))

        val versionBeforeSuggestion = getProductVersion(product.token)

        serviceEventFixture.createHeroImageCropSuggestions(
            productToken = product.token,
            suggestedImage = productImage.copy(tags = listOf("focus_crop")),
            brandToken = brand.token,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductsQueries.findByToken(session, product.token)
            assertThat(dbProduct.images.single().tags).containsExactly("focus_crop")
            assertThat(dbProduct.version).isGreaterThan(versionBeforeSuggestion)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `leaves the product version alone when the suggested image is not one of its images`() {
        val versionBeforeSuggestion = getProductVersion(productToken)

        serviceEventFixture.createHeroImageSuggestions(
            productToken = productToken,
            currentImageToken = currentImageToken,
            suggestedImage = Image(
                token = suggestedImageToken.id,
                url = "https://example.com/suggested.jpg",
            ),
            modelVersion = ModelVersion.V2,
            brandToken = testSetupHelper.createBrand().token,
        )

        assertThat(getProductVersion(productToken)).isEqualTo(versionBeforeSuggestion)
    }

    private fun getProductVersion(productToken: Token<PRODUCT>): Long {
        return transactor.callPrimaryReadOnly { session ->
            ProductsQueries.findByToken(session, productToken).version
        }
    }

    private fun findActiveSuggestionByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        modelVersion: ModelVersion,
    ): DbLayoutListingQualityHeroImageSuggestion? = session.createYawnCriteria(DbLayoutListingQualityHeroImageSuggestionTable) { row ->
        addEq(row.productToken, productToken)
        addEq(row.modelVersion, modelVersion)
        addEq(row.state, ListingQualityHeroImageSuggestionState.ACTIVE)
    }.uniqueResult()
}
