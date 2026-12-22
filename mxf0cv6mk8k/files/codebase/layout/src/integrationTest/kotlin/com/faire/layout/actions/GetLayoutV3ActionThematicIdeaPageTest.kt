package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.OnClickEventNames.THEMATIC_IDEA_PAGE_PRODUCT_GRID
import com.faire.layout.OnClickEventNames.THEMATIC_IDEA_PAGE_PRODUCT_GRID_HEADER
import com.faire.layout.OnClickEventNames.THEMATIC_IDEA_PAGE_RELATED_IDEAS_CAROUSEL
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.ViewLayout
import com.faire.retailers.thematic_ideas.CompassRetailerThematicIdeasDynamoBackedDataProvider
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import com.faire.search.thematic_ideas.ThematicIdeasSetting.THEMATIC_IDEAS_HUB_260819
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.logging.ProductSurfaceContainer.THEMATIC_IDEA_PAGE_PRODUCT_GRID as THEMATIC_IDEA_PAGE_PRODUCT_GRID_CONTAINER

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
@MiskTest(startService = true)
internal class GetLayoutV3ActionThematicIdeaPageTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var thematicIdeasDynamoBackedDataProvider: CompassRetailerThematicIdeasDynamoBackedDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionTester: ImpressionTester

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        faireDynamoDBClient.createTableForProvider(thematicIdeasDynamoBackedDataProvider)
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
    }

    @Test
    fun `viewLayout is returned for a logged-in retailer`() {
        val layout = retailerUser.getThematicIdeaPageViewLayout(ideaToken = Token.generate<THEMATIC_IDEA>().id)
        assertThat(layout).isEqualTo(ViewLayout())
    }

    @Test
    fun `throws BadRequestException when no ideaToken is provided`() {
        assertThatThrownBy {
            retailerUser.getThematicIdeaPageViewLayout(ideaToken = null)
        }.isBadRequest(message = "ideaToken is required")
    }

    @Test
    fun `throws BadRequestException when ideaToken is not a valid thematic idea token`() {
        assertThatThrownBy {
            retailerUser.getThematicIdeaPageViewLayout(ideaToken = "not_a_valid_token")
        }.isBadRequest(message = "ideaToken must be a valid thematic idea token")
    }

    @Test
    fun `throws NotFoundException when there is no retailer session`() {
        val anonymousUser = anonymousUserTesterFactory.create()
        assertThatThrownBy {
            anonymousUser.getThematicIdeaPageViewLayout(ideaToken = Token.generate<THEMATIC_IDEA>().id)
        }.isNotFound()
    }

    @Test
    fun `throws NotFoundException when the THEMATIC_IDEAS_HUB_260819 setting is disabled`() {
        settingsMutator.writeSingleValue(THEMATIC_IDEAS_HUB_260819, false)

        assertThatThrownBy {
            retailerUser.getThematicIdeaPageViewLayout(ideaToken = Token.generate<THEMATIC_IDEA>().id)
        }.isNotFound()
    }

    @Test
    fun `renders a related ideas carousel excluding the currently viewed idea`() {
        settingsMutator.writeSingleValue(THEMATIC_IDEAS_HUB_260819, true)
        val viewedIdea = seedIdea(rank = 1)
        val relatedIdea = seedIdea(rank = 2)

        val layout = retailerUser.getThematicIdeaPageViewLayout(ideaToken = viewedIdea.token.id)

        val component = layout.getComponentByName(THEMATIC_IDEA_PAGE_RELATED_IDEAS_CAROUSEL)
        assertThat(component?.carouselComponent?.tiles).hasSize(1)
        assertThat(component?.carouselComponent?.tiles?.single()?.loggingData?.instanceIdentifier)
            .isEqualTo(relatedIdea.token.id)
    }

    @Test
    fun `renders no related ideas carousel when the retailer has no other eligible ideas`() {
        settingsMutator.writeSingleValue(THEMATIC_IDEAS_HUB_260819, true)
        val viewedIdea = seedIdea(rank = 1)

        val layout = retailerUser.getThematicIdeaPageViewLayout(ideaToken = viewedIdea.token.id)

        assertThat(layout.getComponentByName(THEMATIC_IDEA_PAGE_RELATED_IDEAS_CAROUSEL)).isNull()
    }

    @Test
    fun `renders a product grid for the currently viewed idea`() {
        settingsMutator.writeSingleValue(THEMATIC_IDEAS_HUB_260819, true)
        val viewedIdea = seedIdea(rank = 1)

        val layout = retailerUser.getThematicIdeaPageViewLayout(ideaToken = viewedIdea.token.id)

        val grid = layout.getComponentByName(THEMATIC_IDEA_PAGE_PRODUCT_GRID)
        assertThat(grid?.gridComponent?.tiles).hasSize(1)
        assertThat(grid?.gridComponent?.tiles?.single()?.loggingData?.instanceIdentifier)
            .isEqualTo(viewedIdea.productTokens.single().id)
    }

    @Test
    fun `records an impression request and product impressions for the product grid`() {
        settingsMutator.writeSingleValue(THEMATIC_IDEAS_HUB_260819, true)
        val viewedIdea = seedIdea(rank = 1)

        retailerUser.getThematicIdeaPageViewLayout(ideaToken = viewedIdea.token.id)

        val impressionRequest = impressionTester.getImpressionRequests().single()
        assertThat(impressionRequest.productSurfaceContainers).isEqualTo(THEMATIC_IDEA_PAGE_PRODUCT_GRID_CONTAINER.name)

        val productImpression = impressionTester.getProductImpressions().single()
        assertThat(productImpression.productToken).isEqualTo(viewedIdea.productTokens.single().id)
        assertThat(productImpression.requestId).isEqualTo(impressionRequest.requestId)
        assertThat(productImpression.productSurfaceContainer).isEqualTo(THEMATIC_IDEA_PAGE_PRODUCT_GRID_CONTAINER)
    }

    @Test
    fun `renders no product grid when the viewed idea does not exist for the retailer`() {
        settingsMutator.writeSingleValue(THEMATIC_IDEAS_HUB_260819, true)

        val layout = retailerUser.getThematicIdeaPageViewLayout(ideaToken = Token.generate<THEMATIC_IDEA>().id)

        assertThat(layout.getComponentByName(THEMATIC_IDEA_PAGE_PRODUCT_GRID)).isNull()
    }

    @Test
    fun `renders a header for the currently viewed idea, with its name and description`() {
        settingsMutator.writeSingleValue(THEMATIC_IDEAS_HUB_260819, true)
        val viewedIdea = seedIdea(rank = 1)

        val layout = retailerUser.getThematicIdeaPageViewLayout(ideaToken = viewedIdea.token.id)

        val header = layout.getComponentByName(THEMATIC_IDEA_PAGE_PRODUCT_GRID_HEADER)
        assertThat(header?.headerComponent?.taglineElement?.slateTextSegments?.single()?.content)
            .isEqualTo("Idea for you")
        assertThat(header?.headerComponent?.titleElement?.slateTextSegments?.single()?.content)
            .isEqualTo(viewedIdea.name)
        assertThat(header?.headerComponent?.subTitleElement?.slateTextSegments?.single()?.content)
            .isEqualTo(viewedIdea.description)
    }

    @Test
    fun `renders no header when the viewed idea does not exist for the retailer`() {
        settingsMutator.writeSingleValue(THEMATIC_IDEAS_HUB_260819, true)

        val layout = retailerUser.getThematicIdeaPageViewLayout(ideaToken = Token.generate<THEMATIC_IDEA>().id)

        assertThat(layout.getComponentByName(THEMATIC_IDEA_PAGE_PRODUCT_GRID_HEADER)).isNull()
    }

    private fun seedIdea(rank: Int): ThematicIdeaData {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token, bestImage = testSetupHelper.createImage())
        val ideaToken = Token.generate<THEMATIC_IDEA>()
        val idea = ThematicIdeaData(
            token = ideaToken,
            retailerToken = retailerUser.token,
            name = "Cozy Autumn Picks",
            description = "Warm up your shelves",
            productTokens = listOf(product.token),
            rank = rank,
        )
        thematicIdeasDynamoBackedDataProvider.putItem(key = retailerUser.token to ideaToken, value = idea)
        return idea
    }
}
