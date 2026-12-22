package com.faire.layout.actions

import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.pos.products.RetailerProductsYouMayKnowDataProvider
import com.faire.data.provider.DataProviderTester
import com.faire.layout.OnClickEventNames.POS_PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX
import com.faire.layout.OnClickEventNames.PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.server_driven_ui_page_composers.directComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Component
import com.faire.retailers.RetailerOfflineIdDynamoBackedDataProvider
import com.faire.retailers.nux.NuxOfflineProductsYouMayKnowDataProvider
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.RetailerPosLinkEvent.Status.LINKED
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.tasks.TestTaskRunner
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTableFor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class GetLayoutV3ActionBrandPageRecommendationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var nuxOfflineProductsYouMayKnowDataProvider: NuxOfflineProductsYouMayKnowDataProvider

    @Inject
    private lateinit var retailerOfflineIdDynamoBackedDataProvider: RetailerOfflineIdDynamoBackedDataProvider

    @Inject
    private lateinit var retailerProductsYouMayKnowDataProvider: RetailerProductsYouMayKnowDataProvider

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        dynamoDBTableFactory.recreateTableFor(nuxOfflineProductsYouMayKnowDataProvider)
        dynamoDBTableFactory.recreateTableFor(retailerOfflineIdDynamoBackedDataProvider)
        dynamoDBTableFactory.recreateTableFor(retailerProductsYouMayKnowDataProvider)
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `the sdui display page type can be retrieved`() {
        val component = fetchSinglePymkCarousel(withPosRecommendations = false)

        assertThat(component.loggingData!!.componentName).isEqualTo("web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX")

        val sduiWarningMessage =
            TestWarningAppender.takeLastMessageContaining("Failed to find supported SDUI page type for")
        assertThat(sduiWarningMessage).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `POS PYMK carousel replaces the NUX PYMK carousel`() {
        val component = fetchSinglePymkCarousel(withPosRecommendations = true)

        assertThat(component.loggingData!!.componentName).isEqualTo("web_$POS_PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `NUX PYMK carousel keeps legacy tiles when the evaluate experiment is off`() {
        val component = fetchSinglePymkCarousel(withPosRecommendations = false)

        assertLegacyTilesWithBrandInfo(component)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `NUX PYMK carousel emits renderable tiles when the evaluate experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)

        val component = fetchSinglePymkCarousel(withPosRecommendations = false)

        assertThat(component.loggingData!!.componentName).isEqualTo("web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX")
        assertRenderableTilesWithBrandInfo(component)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `POS PYMK carousel keeps legacy tiles when the evaluate experiment is off`() {
        val component = fetchSinglePymkCarousel(withPosRecommendations = true)

        assertLegacyTilesWithBrandInfo(component)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `POS PYMK carousel emits renderable tiles when the evaluate experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)

        val component = fetchSinglePymkCarousel(withPosRecommendations = true)

        assertThat(component.loggingData!!.componentName).isEqualTo("web_$POS_PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX")
        assertRenderableTilesWithBrandInfo(component)
    }

    private fun fetchSinglePymkCarousel(withPosRecommendations: Boolean): Component {
        val retailerUser = retailerUserTesterFactory.create()
        val retailerToken = retailerUser.token
        val offlineId = "offline-${retailerToken.id}"
        val brandToken = testSetupHelper.createBrand().token

        if (withPosRecommendations) {
            testSetupHelper.createPosLink(retailerToken, LINKED, SHOPIFY)
            dataProviderTester.insertIntoDynamo(
                retailerProductsYouMayKnowDataProvider,
                mapOf(retailerToken to List(3) { testSetupHelper.createProductForBrand(brandToken).token }),
            )
            retailerProductsYouMayKnowDataProvider.invalidateAll()
        }

        dataProviderTester.insertIntoDynamo(
            nuxOfflineProductsYouMayKnowDataProvider,
            mapOf(offlineId to List(3) { testSetupHelper.createProductForBrand(brandToken).token }),
        )
        nuxOfflineProductsYouMayKnowDataProvider.invalidateAll()
        dataProviderTester.insertIntoDynamo(
            retailerOfflineIdDynamoBackedDataProvider,
            mapOf(retailerToken to RetailerOfflineIdDynamoBackedDataProvider.OfflineIdData(offlineId = offlineId)),
        )
        retailerOfflineIdDynamoBackedDataProvider.invalidateAll()

        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        return retailerUser.getBrandPageSDUIComponents(brandToken).content.single().directComponents().single()
    }

    private fun assertLegacyTilesWithBrandInfo(component: Component) {
        val tiles = component.carouselComponent!!.tiles
        assertThat(tiles).hasSize(3)
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile!!.brand).isNotNull()
        }
    }

    private fun assertRenderableTilesWithBrandInfo(component: Component) {
        val tiles = component.carouselComponent!!.tiles
        assertThat(tiles).hasSize(3)
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo).isNotNull()
        }
    }
}
