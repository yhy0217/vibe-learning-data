package com.faire.layout.actions

import com.faire.address.Country
import com.faire.category.CategoryPathIdentifiers.HOLIDAY_SHOP
import com.faire.category.LayoutCategoryTreeTestHelper
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.SeasonalHubSetting.SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SENTINEL_SETTING_ASSIGNED_ON_VIEW = "OTHER_SETTING"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class GetLayoutV3ActionHubProductSearchTest {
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
    private lateinit var categoryTreeTestHelper: LayoutCategoryTreeTestHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        categoryTreeTestHelper.setupBrowseHubNodes()
        retailerUserTester = retailerUserTesterFactory.create()
    }

    @Test
    fun `seasonal hub grid is fetched from the catnav rpc not product search`() {
        settingsMutator.writeSingleValue(SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027, true)
        val catNavProducts = createProducts(count = 2)
        searchServiceClient.overrideProducts(HOLIDAY_SHOP, filterKeys = listOf(), results = catNavProducts)
        searchServiceClient.overrideProductsForQuery(
            "Holiday",
            filterKeys = listOf(),
            productTokens = createProducts(count = 3),
        )

        val response = fetchFilteredComponents(HOLIDAY_SHOP)

        assertThat(response.productTokens()).containsExactlyElementsOf(catNavProducts.map { it.id })
        assertThat(searchServiceClient.getPreviousSearchProductsCatNavRequest()!!.categoryPathIdentifier)
            .isEqualTo(HOLIDAY_SHOP)
        assertThat(searchServiceClient.getPreviousSearchProductsCatNavRequest()!!.productContainerDefinition)
            .isEqualTo(
                ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.CATEGORY_PRODUCT_RESULTS_PRODUCTS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        assertThat(searchServiceClient.getPreviousSearchProductsRpcSduiRequest()).isNull()
    }

    @Test
    fun `grid does not invent the setting when the catnav rpc omits it`() {
        settingsMutator.writeSingleValue(SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027, true)
        val catNavProducts = createProducts(count = 2)
        searchServiceClient.overrideProducts(HOLIDAY_SHOP, filterKeys = listOf(), results = catNavProducts)
        searchServiceClient.overrideSettingsToAssignOnGridView(setOf(SENTINEL_SETTING_ASSIGNED_ON_VIEW))

        val response = fetchFilteredComponents(HOLIDAY_SHOP)

        assertThat(response.productTokens()).containsExactlyElementsOf(catNavProducts.map { it.id })
        assertThat(response.settingNamesAssignedOnView()).contains(SENTINEL_SETTING_ASSIGNED_ON_VIEW)
        assertThat(response.settingNamesAssignedOnView()).doesNotContain(SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027.name)
    }

    @Test
    fun `grid still forwards an assignment returned by the catnav rpc`() {
        settingsMutator.writeSingleValue(SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027, true)
        searchServiceClient.overrideProducts(HOLIDAY_SHOP, filterKeys = listOf(), results = createProducts(count = 2))
        searchServiceClient.overrideSettingsToAssignOnGridView(setOf(SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027.name))

        val response = fetchFilteredComponents(HOLIDAY_SHOP)

        assertThat(response.productTokens()).isNotEmpty()
        assertThat(response.settingNamesAssignedOnView()).contains(SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027.name)
        assertThat(searchServiceClient.getPreviousSearchProductsRpcSduiRequest()).isNull()
    }

    private fun fetchFilteredComponents(pathIdentity: String): GetSDUIFilteredComponentsResponse =
        retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = pathIdentity,
            filterKeys = listOf(),
            pageNumber = 1L,
            pageSize = 10,
        )

    private fun createProducts(count: Int): List<Token<PRODUCT>> {
        val brand = testSetupHelper.createBrand(madeInCountry = Country.USA)
        return (1..count).map {
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                taxonomyType = "Bomber Jacket - Women's",
                name = "Holiday shop product",
                categories = listOf("women", "women|apparel", "women|apparel|outerwear"),
            ).token
        }
    }

    private fun GetSDUIFilteredComponentsResponse.productTokens(): List<String> =
        layoutComponents!!.components.mapNotNull {
            it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token
        }

    private fun GetSDUIFilteredComponentsResponse.settingNamesAssignedOnView(): List<String> =
        layoutComponents!!.components.flatMap { component ->
            component.onView.mapNotNull { it.assignSetting?.settingName }
        }
}
