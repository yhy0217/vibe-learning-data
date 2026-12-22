package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product_listing_quality.TestProductExperimentation
import com.faire.product_listing_quality.decision.ListingQualityProductContentDecisionsDynamoBackedDataProvider
import com.faire.product_listing_quality.decision.ProductContentDecision
import com.faire.proto.data.Image
import com.faire.proto.data.OrderItem
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.settings.CoreProductListingQualitySettings.PRODUCT_IMAGE_DECISION_CACHE_ENABLED
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import com.faire.settings.TestProductListingQualitySettings.ENABLE_HIS_RETAILER_EXPERIENCE_TEST_1_260217
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutBuyItAgainRecommenderServiceHisImageTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var buyItAgainRecommenderService: BuyItAgainRecommenderService

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productExperimentation: TestProductExperimentation

    @Inject
    private lateinit var productContentDecisions: ListingQualityProductContentDecisionsDynamoBackedDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @BeforeEach
    fun setUp() {
        faireDynamoDBClient.createTableForProvider(productContentDecisions)
        settingsMutator.writeSingleValue(PRODUCT_IMAGE_DECISION_CACHE_ENABLED, false)
        settingAssignmentRecorder.reset()
    }

    @Test
    fun `previously ordered summary uses the HIS bandit image when enrolled`() {
        productExperimentation.setupExperimentationWithAssignment(
            enableHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
        )
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val product = createDeliveredProductWithBanditImages(brand.token, retailerUser.token)

        val summary = retailerUser.inSession {
            buyItAgainRecommenderService.getPreviouslyOrderedSummary(
                retailerToken = retailerUser.token,
                brandToken = brand.token,
            )
        }

        with(summary) {
            assertThat(mostRecentlyPurchasedImage?.token).isEqualTo(product.chosenImageToken)
            assertThat(mostRecentlyPurchasedImage?.token).isNotEqualTo(product.heroImageToken)
        }
        settingAssignmentRecorder.assertAssignments(ENABLE_HIS_RETAILER_EXPERIENCE_TEST_1_260217)
    }

    @Test
    fun `previously ordered summary keeps the original image and records assignment for the control group`() {
        productExperimentation.setupExperimentationWithAssignment(
            controlHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
        )
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val product = createDeliveredProductWithBanditImages(brand.token, retailerUser.token)

        val summary = retailerUser.inSession {
            buyItAgainRecommenderService.getPreviouslyOrderedSummary(
                retailerToken = retailerUser.token,
                brandToken = brand.token,
            )
        }

        assertThat(summary.mostRecentlyPurchasedImage?.token).isEqualTo(product.heroImageToken)
        settingAssignmentRecorder.assertAssignments(ENABLE_HIS_RETAILER_EXPERIENCE_TEST_1_260217)
    }

    private data class BanditProductImages(
        val heroImageToken: String,
        val chosenImageToken: String,
    )

    private fun createDeliveredProductWithBanditImages(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
    ): BanditProductImages {
        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val chosenImage = testSetupHelper.createImage(type = Image.Type.PRODUCT)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            images = listOf(heroImage, chosenImage),
            bestImage = heroImage,
            createProductOption = false,
        )
        val option = testSetupHelper.createProductOption(productToken = product.token, brandToken = brandToken)
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailerToken,
            productToken = product.token,
            productOptionToken = option.token,
            brandToken = brandToken,
            state = OrderItem.State.DELIVERED,
        )
        seedBanditDecision(product.token, chosenImage.token!!.toToken())
        return BanditProductImages(
            heroImageToken = heroImage.token!!,
            chosenImageToken = chosenImage.token!!,
        )
    }

    private fun seedBanditDecision(productToken: Token<PRODUCT>, chosenImageToken: Token<IMAGE>) {
        productContentDecisions.putItem(
            productToken,
            ProductContentDecision(
                productToken = productToken,
                heroImageBandit = ProductContentDecision.HeroImageBandit(
                    policyVersion = ModelVersion.HIS_BANDIT_V3.name,
                    arms = listOf(
                        ProductContentDecision.HeroImageBandit.Arm(
                            imageToken = chosenImageToken,
                            propensity = 1.0,
                        ),
                    ),
                ),
            ),
        )
    }
}
