package com.faire.layout.replication

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbLayoutProductListingQualityRecommendation
import com.faire.layout.persistence.DbLayoutProductListingQualityRecommendationTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion.V1
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.TITLE_DESCRIPTION
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val RECOMMENDED_IMAGE_TOKEN = "i_1000000".toToken<IMAGE>()
private val OVERRIDE_IMAGE_TOKEN = "i_1000001".toToken<IMAGE>()
private val REPLACED_IMAGE_TOKEN = "i_1000002".toToken<IMAGE>()
private const val RECOMMENDED_TEXT = "Recommended Text"
private const val OVERRIDE_TEXT = "Override Text"
private const val REPLACED_TEXT = "Replaced Text"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductListingQualityRecommendationEventConsumerTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent

    @BeforeEach
    fun setup() {
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.createProductForBrand(brand.token)
    }

    @Test
    fun `consume and update a ProductListingQualityRecommendationEvent for a title+description recommendation`() {
        testSetupHelper.createNewListingQualityTitleDescriptionRecommendation(
            productToken = product.token,
            brandToken = brand.token,
            recommendedTitle = RECOMMENDED_TEXT,
            overrideTitle = null,
            replacedTitle = REPLACED_TEXT,
            titleRecommendationModelVersion = V1,
            recommendedDescription = RECOMMENDED_TEXT,
            overrideDescription = null,
            replacedDescription = REPLACED_TEXT,
            applicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED,
        )

        transactor.callReplicaReadOnly { session ->
            val dbRecommendation = findAppliedRecommendationByProductToken(session, product.token)!!
            with(dbRecommendation) {
                assertThat(productToken).isEqualTo(product.token)
                assertThat(state).isEqualTo(ProductListingQualityRecommendationState.APPLIED)
                assertThat(recommendationType).isEqualTo(TITLE_DESCRIPTION)
                assertThat(replacedTitle).isEqualTo(REPLACED_TEXT)
                assertThat(replacedDescription).isEqualTo(REPLACED_TEXT)
                assertThat(replacedImage).isNull()
                assertThat(descriptionRecommendation?.recommendedDescription).isEqualTo(RECOMMENDED_TEXT)
                assertThat(descriptionRecommendation?.replacedDescription).isEqualTo(REPLACED_TEXT)
            }
        }

        testSetupHelper.updateListingQualityRecommendations(product.token) { event ->
            event.copy(
                titleRecommendation = ProductListingQualityRecommendationEvent.TitleRecommendation(
                    recommendedTitle = RECOMMENDED_TEXT,
                    overrideTitle = OVERRIDE_TEXT,
                    replacedTitle = OVERRIDE_TEXT,
                    applicationRule = APPLY_EDITED,
                    modelVersion = V1,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbRecommendation = findAppliedRecommendationByProductToken(session, product.token)!!
            assertThat(dbRecommendation.replacedTitle).isEqualTo(OVERRIDE_TEXT)
        }

        testSetupHelper.updateListingQualityRecommendations(product.token) { event ->
            event.copy(state = ProductListingQualityRecommendationState.STALE)
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(findAppliedRecommendationByProductToken(session, product.token)).isNull()
        }
    }

    @Test
    fun `consume a ProductListingQualityRecommendationEvent that clears a child recommendation`() {
        testSetupHelper.createNewListingQualityTitleDescriptionRecommendation(
            productToken = product.token,
            brandToken = brand.token,
            recommendedTitle = RECOMMENDED_TEXT,
            overrideTitle = null,
            replacedTitle = REPLACED_TEXT,
            titleRecommendationModelVersion = V1,
            recommendedDescription = RECOMMENDED_TEXT,
            overrideDescription = null,
            replacedDescription = REPLACED_TEXT,
            applicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED,
        )

        testSetupHelper.updateListingQualityRecommendations(product.token) { event ->
            event.copy(descriptionRecommendation = null)
        }

        transactor.callReplicaReadOnly { session ->
            val dbRecommendation = findAppliedRecommendationByProductToken(session, product.token)!!
            assertThat(dbRecommendation.descriptionRecommendation).isNull()
            assertThat(dbRecommendation.replacedDescription).isNull()
            assertThat(dbRecommendation.replacedTitle).isEqualTo(REPLACED_TEXT)
        }

        testSetupHelper.updateListingQualityRecommendations(product.token) { event ->
            event.copy(titleRecommendation = null)
        }

        transactor.callReplicaReadOnly { session ->
            val dbRecommendation = findAppliedRecommendationByProductToken(session, product.token)!!
            assertThat(dbRecommendation.replacedTitle).isNull()
            assertThat(dbRecommendation.replacedTitleModelVersion).isNull()
        }
    }

    @Test
    fun `consume and update a ProductListingQualityRecommendationEvent for a hero image recommendation`() {
        testSetupHelper.createNewListingQualityHeroImageRecommendation(
            productToken = product.token,
            brandToken = product.brandToken,
            recommendedImageToken = RECOMMENDED_IMAGE_TOKEN,
            overrideImageToken = null,
            replacedImageToken = REPLACED_IMAGE_TOKEN,
            applicationRule = ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED,
        )

        transactor.callReplicaReadOnly { session ->
            val dbRecommendation = findAppliedRecommendationByProductToken(session, product.token)!!
            assertThat(dbRecommendation.productToken).isEqualTo(product.token)
            assertThat(dbRecommendation.state).isEqualTo(ProductListingQualityRecommendationState.APPLIED)
            assertThat(dbRecommendation.recommendationType).isEqualTo(HERO_IMAGE_AUTO_CROP)
            assertThat(dbRecommendation.replacedImage?.token).isEqualTo(REPLACED_IMAGE_TOKEN)
            assertThat(dbRecommendation.replacedTitle).isNull()
            assertThat(dbRecommendation.replacedDescription).isNull()
        }

        testSetupHelper.updateListingQualityRecommendations(product.token) { event ->
            event.copy(
                heroImageRecommendation = ProductListingQualityRecommendationEvent.HeroImageRecommendation(
                    recommendedImageToken = RECOMMENDED_IMAGE_TOKEN,
                    overrideImageToken = OVERRIDE_IMAGE_TOKEN,
                    replacedImageToken = OVERRIDE_IMAGE_TOKEN,
                    replacedImage = Image(token = OVERRIDE_IMAGE_TOKEN.id, url = ""),
                    applicationRule = APPLY_EDITED,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbRecommendation = findAppliedRecommendationByProductToken(session, product.token)!!
            assertThat(dbRecommendation.replacedImage?.token).isEqualTo(OVERRIDE_IMAGE_TOKEN)
        }

        testSetupHelper.updateListingQualityRecommendations(product.token) { event ->
            event.copy(state = ProductListingQualityRecommendationState.STALE)
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(findAppliedRecommendationByProductToken(session, product.token)).isNull()
        }
    }

    private fun findAppliedRecommendationByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbLayoutProductListingQualityRecommendation? {
        return session.createYawnCriteria(DbLayoutProductListingQualityRecommendationTable) { row ->
            addEq(row.productToken, productToken)
            addEq(row.state, ProductListingQualityRecommendationState.APPLIED)
        }.uniqueResult()
    }
}
