package com.faire.carts.replication

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbProductListingQualityRecommendation
import com.faire.carts.persistence.DbProductListingQualityRecommendationTable
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion.V1
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.TITLE_DESCRIPTION
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val RECOMMENDED_TITLE = "recommended title"
private const val OVERRIDE_TITLE = "override title"
private const val REPLACED_TITLE = "replaced title"
private const val RECOMMENDED_DESCRIPTION = "recommended description"
private const val OVERRIDE_DESCRIPTION = "override description"
private const val REPLACED_DESCRIPTION = "replaced description"
private val RECOMMENDED_IMAGE_TOKEN = "i_recommended".toToken<IMAGE>()
private val OVERRIDE_IMAGE_TOKEN = "i_override".toToken<IMAGE>()
private val REPLACED_IMAGE_TOKEN = "i_replaced".toToken<IMAGE>()

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class ListingQualityRecommendationEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent

    @BeforeEach
    fun setup() {
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
    }

    @Test
    fun `event consumer successfully replicates title and description recommendation data when setting is on`() {
        testSetupHelper.createListingQualityRecommendationTitleDescription(
            productToken = product.token,
            brandToken = brand.token,
            state = ProductListingQualityRecommendationState.NEW,
            recommendedTitle = RECOMMENDED_TITLE,
            overrideTitle = OVERRIDE_TITLE,
            replacedTitle = REPLACED_TITLE,
            titleRecommendationModelVersion = V1,
            titleApplicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED,
            recommendedDescription = RECOMMENDED_DESCRIPTION,
            overrideDescription = OVERRIDE_DESCRIPTION,
            replacedDescription = REPLACED_DESCRIPTION,
            descriptionApplicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED,
        )

        assertTitleDescription(
            productToken = product.token,
            recommendationState = ProductListingQualityRecommendationState.NEW,
            expectedRecommendedTitle = RECOMMENDED_TITLE,
            expectedOverrideTitle = OVERRIDE_TITLE,
            expectedReplacedTitle = REPLACED_TITLE,
            titleApplicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED,
            expectedRecommendedDescription = RECOMMENDED_DESCRIPTION,
            expectedOverrideDescription = OVERRIDE_DESCRIPTION,
            expectedReplacedDescription = REPLACED_DESCRIPTION,
            descriptionApplicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED,
            modelVersion = V1,
        )

        testSetupHelper.updateListingQualityRecommendation(product.token) { event ->
            event.copy(
                titleRecommendation = ProductListingQualityRecommendationEvent.TitleRecommendation(
                    recommendedTitle = RECOMMENDED_TITLE,
                    overrideTitle = "override title 2",
                    replacedTitle = "replaced title 2",
                    applicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED,
                    modelVersion = V1,
                ),
                descriptionRecommendation = ProductListingQualityRecommendationEvent.DescriptionRecommendation(
                    recommendedDescription = RECOMMENDED_DESCRIPTION,
                    overrideDescription = "override description 2",
                    replacedDescription = "replaced description 2",
                    applicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED,
                ),
            )
        }

        assertTitleDescription(
            productToken = product.token,
            recommendationState = ProductListingQualityRecommendationState.NEW,
            expectedRecommendedTitle = RECOMMENDED_TITLE,
            expectedOverrideTitle = "override title 2",
            expectedReplacedTitle = "replaced title 2",
            titleApplicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED,
            expectedRecommendedDescription = RECOMMENDED_DESCRIPTION,
            expectedOverrideDescription = "override description 2",
            expectedReplacedDescription = "replaced description 2",
            descriptionApplicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED,
            modelVersion = V1,
        )
    }

    @Test
    fun `event consumer deletes a child recommendation that is cleared from the event`() {
        testSetupHelper.createListingQualityRecommendationTitleDescription(
            productToken = product.token,
            brandToken = brand.token,
            state = ProductListingQualityRecommendationState.NEW,
            recommendedTitle = RECOMMENDED_TITLE,
            titleRecommendationModelVersion = V1,
            recommendedDescription = RECOMMENDED_DESCRIPTION,
        )

        testSetupHelper.updateListingQualityRecommendation(product.token) { event ->
            event.copy(descriptionRecommendation = null)
        }

        transactor.callReplicaReadOnly { session ->
            val dbRecommendation = findNewRecommendationByProductToken(session, product.token)!!
            assertThat(dbRecommendation.descriptionRecommendation).isNull()
            assertThat(dbRecommendation.titleRecommendation!!.recommendedTitle).isEqualTo(RECOMMENDED_TITLE)
        }
    }

    @Test
    fun `event consumer deletes title and hero image recommendations cleared from the same event`() {
        testSetupHelper.createListingQualityRecommendationTitleDescription(
            productToken = product.token,
            brandToken = brand.token,
            state = ProductListingQualityRecommendationState.NEW,
            recommendedTitle = RECOMMENDED_TITLE,
            titleRecommendationModelVersion = V1,
            recommendedDescription = RECOMMENDED_DESCRIPTION,
        )
        testSetupHelper.updateListingQualityRecommendation(product.token) { event ->
            event.copy(
                heroImageRecommendation = ProductListingQualityRecommendationEvent.HeroImageRecommendation(
                    recommendedImageToken = RECOMMENDED_IMAGE_TOKEN,
                    overrideImageToken = null,
                    replacedImageToken = null,
                    applicationRule = null,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbRecommendation = findNewRecommendationByProductToken(session, product.token)!!
            assertThat(dbRecommendation.heroImageRecommendation!!.recommendedImageToken)
                .isEqualTo(RECOMMENDED_IMAGE_TOKEN)
        }

        testSetupHelper.updateListingQualityRecommendation(product.token) { event ->
            event.copy(titleRecommendation = null, heroImageRecommendation = null)
        }

        transactor.callReplicaReadOnly { session ->
            val dbRecommendation = findNewRecommendationByProductToken(session, product.token)!!
            assertThat(dbRecommendation.titleRecommendation).isNull()
            assertThat(dbRecommendation.heroImageRecommendation).isNull()
            assertThat(dbRecommendation.descriptionRecommendation!!.recommendedDescription)
                .isEqualTo(RECOMMENDED_DESCRIPTION)
        }
    }

    @Test
    fun `event consumer successfully replicates hero image recommendation data when setting is on`() {
        testSetupHelper.createListingQualityRecommendationHeroImage(
            productToken = product.token,
            brandToken = brand.token,
            state = ProductListingQualityRecommendationState.NEW,
            recommendedImageToken = RECOMMENDED_IMAGE_TOKEN,
            overrideImageToken = OVERRIDE_IMAGE_TOKEN,
            replacedImageToken = REPLACED_IMAGE_TOKEN,
            applicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED,
        )

        transactor.callReplicaReadOnly { session ->
            val dbRecommendation = findNewRecommendationByProductToken(session, product.token)!!
            assertThat(dbRecommendation.productToken).isEqualTo(product.token)
            assertThat(dbRecommendation.recommendationType).isEqualTo(HERO_IMAGE_AUTO_CROP)
            with(dbRecommendation.heroImageRecommendation!!) {
                assertThat(recommendedImageToken).isEqualTo(RECOMMENDED_IMAGE_TOKEN)
                assertThat(replacedImageToken).isEqualTo(REPLACED_IMAGE_TOKEN)
                assertThat(overrideImageToken).isEqualTo(OVERRIDE_IMAGE_TOKEN)
                assertThat(applicationRule).isEqualTo(ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED)
            }
        }
    }

    private fun findNewRecommendationByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbProductListingQualityRecommendation? {
        return session.createYawnCriteria(DbProductListingQualityRecommendationTable) { recommendations ->
            addEq(recommendations.productToken, productToken)
            addEq(recommendations.state, ProductListingQualityRecommendationState.NEW)
        }.uniqueResult()
    }

    private fun assertTitleDescription(
        productToken: Token<PRODUCT>,
        recommendationState: ProductListingQualityRecommendationState,
        expectedRecommendedTitle: String?,
        expectedOverrideTitle: String?,
        expectedReplacedTitle: String?,
        titleApplicationRule: ProductListingQualityRecommendation.ApplicationRule,
        expectedRecommendedDescription: String?,
        expectedOverrideDescription: String?,
        expectedReplacedDescription: String?,
        descriptionApplicationRule: ProductListingQualityRecommendation.ApplicationRule,
        modelVersion: ModelVersion,
    ) {
        transactor.callReplicaReadOnly { session ->
            val dbRecommendation = findNewRecommendationByProductToken(session, productToken)!!
            assertThat(dbRecommendation.productToken).isEqualTo(productToken)
            assertThat(dbRecommendation.state).isEqualTo(recommendationState)
            assertThat(dbRecommendation.recommendationType).isEqualTo(TITLE_DESCRIPTION)
            with(dbRecommendation.titleRecommendation!!) {
                assertThat(recommendedTitle).isEqualTo(expectedRecommendedTitle)
                assertThat(overrideTitle).isEqualTo(expectedOverrideTitle)
                assertThat(replacedTitle).isEqualTo(expectedReplacedTitle)
                assertThat(applicationRule).isEqualTo(titleApplicationRule)
                assertThat(modelVersion).isEqualTo(modelVersion)
            }
            with(dbRecommendation.descriptionRecommendation!!) {
                assertThat(recommendedDescription).isEqualTo(expectedRecommendedDescription)
                assertThat(overrideDescription).isEqualTo(expectedOverrideDescription)
                assertThat(replacedDescription).isEqualTo(expectedReplacedDescription)
                assertThat(applicationRule).isEqualTo(descriptionApplicationRule)
            }
        }
    }
}
