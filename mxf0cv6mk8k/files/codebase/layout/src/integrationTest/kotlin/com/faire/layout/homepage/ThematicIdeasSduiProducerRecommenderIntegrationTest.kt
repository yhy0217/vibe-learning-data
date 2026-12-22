package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.THEMATIC_IDEAS_CAROUSEL
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.users.RetailerUserTester
import com.faire.retailers.thematic_ideas.CompassRetailerThematicIdeasDynamoBackedDataProvider
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import com.faire.search.thematic_ideas.ThematicIdeasSetting.THEMATIC_IDEAS_HUB_260819
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
@MiskTest(startService = true)
internal class ThematicIdeasSduiProducerRecommenderIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var thematicIdeasDynamoBackedDataProvider: CompassRetailerThematicIdeasDynamoBackedDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        faireDynamoDBClient.createTableForProvider(thematicIdeasDynamoBackedDataProvider)
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `treatment renders the thematic ideas carousel when the retailer has eligible ideas`() {
        settingsMutator.writeSingleValue(THEMATIC_IDEAS_HUB_260819, true)
        seedIdea()

        val component = retailerUser.getHomepageSDUIViewLayout().getComponentByName(THEMATIC_IDEAS_CAROUSEL)

        assertThat(component?.carouselComponent?.tiles).hasSize(1)
    }

    @Test
    fun `control renders an invisible assignment carrier when the retailer has eligible ideas`() {
        settingsMutator.writeSingleValue(THEMATIC_IDEAS_HUB_260819, false)
        seedIdea()

        val component = retailerUser.getHomepageSDUIViewLayout().getComponentByName(THEMATIC_IDEAS_CAROUSEL)

        assertThat(component?.spacerComponent).isNotNull()
        assertThat(component?.carouselComponent).isNull()
        assertThat(component?.onView).isNotEmpty()
    }

    @Test
    fun `no component when the retailer has no eligible ideas`() {
        settingsMutator.writeSingleValue(THEMATIC_IDEAS_HUB_260819, true)

        val component = retailerUser.getHomepageSDUIViewLayout().getComponentByName(THEMATIC_IDEAS_CAROUSEL)

        assertThat(component).isNull()
    }

    private fun seedIdea() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token, bestImage = testSetupHelper.createImage())
        val ideaToken = Token.generate<THEMATIC_IDEA>()
        thematicIdeasDynamoBackedDataProvider.putItem(
            key = retailerUser.token to ideaToken,
            value = ThematicIdeaData(
                token = ideaToken,
                retailerToken = retailerUser.token,
                name = "Cozy Autumn Picks",
                description = "Warm up your shelves",
                productTokens = listOf(product.token),
                rank = 1,
            ),
        )
    }
}
