package com.faire.layout.actions

import com.faire.address.Country
import com.faire.app.AppHeaders
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.CatNavLayoutSetting.CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.data.Tile
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val TAXONOMY_PATH = "women|apparel|outerwear"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class GetLayoutV3ActionCatNavCondensedTilesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailerUserTester = retailerUserTesterFactory.create()
        overrideProducts(productCount = 2)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `mobile app product tiles are condensed iff the setting is enabled`(isEnabled: Boolean) {
        settingsMutator.writeSingleValue(CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109, isEnabled)

        val productTiles = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            fetchFilteredComponents()
        }.layoutComponents!!.components.mapNotNull { it.tileWrapperComponent?.tile?.productTile }

        assertThat(productTiles).hasSize(2)
        if (isEnabled) {
            assertThat(productTiles.map { it.variant }).containsOnly(Tile.ProductTileVariant.CONDENSED)
            assertThat(productTiles.map { it.responsiveVariant }).containsOnlyNulls()
        } else {
            assertThat(productTiles.map { it.variant }).doesNotContain(Tile.ProductTileVariant.CONDENSED)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = [AppHeaders.APP_OS_IOS, AppHeaders.APP_OS_ANDROID])
    fun `is assigned on first product tile view on the mobile app`(appOs: String) {
        val assignedSettingsByTile = actionScopedRequestInformationProvider.asMobileClient(appOs = appOs) {
            fetchFilteredComponents()
        }.layoutComponents!!.components
            .filter { it.tileWrapperComponent?.tile?.productTile != null }
            .map { component -> component.onView.mapNotNull { it.assignSetting?.settingName } }

        assertThat(assignedSettingsByTile).hasSize(2)
        assertThat(assignedSettingsByTile.first()).contains(CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109.name)
        assertThat(assignedSettingsByTile.last()).doesNotContain(CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109.name)
    }

    @Test
    fun `is not assigned on web`() {
        val response = actionScopedRequestInformationProvider.asWebBrowser { fetchFilteredComponents() }

        assertThat(response.layoutComponents!!.components).isNotEmpty()
        assertThat(
            response.layoutComponents!!.components.flatMap { component ->
                component.onView.mapNotNull { it.assignSetting?.settingName }
            },
        ).doesNotContain(CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109.name)
    }

    private fun fetchFilteredComponents(): GetSDUIFilteredComponentsResponse =
        retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = TAXONOMY_PATH,
            filterKeys = listOf(),
            pageNumber = 1L,
            pageSize = 10,
        )

    private fun overrideProducts(productCount: Int) {
        val brand = testSetupHelper.createBrand(madeInCountry = Country.USA)
        val productTokens: List<Token<PRODUCT>> = (1..productCount).map {
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                taxonomyType = "Bomber Jacket - Women's",
                name = "CatNav condensed tile product",
                categories = listOf("women", "women|apparel", TAXONOMY_PATH),
            ).token
        }
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = TAXONOMY_PATH,
            filterKeys = listOf(),
            results = productTokens,
        )
    }
}
