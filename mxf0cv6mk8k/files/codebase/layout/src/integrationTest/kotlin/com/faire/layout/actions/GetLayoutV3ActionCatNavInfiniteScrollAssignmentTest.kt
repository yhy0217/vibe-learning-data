package com.faire.layout.actions

import com.faire.address.Country
import com.faire.category.CategoryPathIdentifiers.FALL_SHOP
import com.faire.category.CategoryPathIdentifiers.TRENDING
import com.faire.category.LayoutCategoryTreeTestHelper
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.CatNavLayoutSetting.CATNAV_INFINITE_SCROLL_WEB_261014
import com.faire.layout.CatNavLayoutSetting.CATNAV_REDESIGN_XP_261120
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TAXONOMY_PATH = "women|apparel|outerwear"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class GetLayoutV3ActionCatNavInfiniteScrollAssignmentTest {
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

    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailerUserTester = retailerUserTesterFactory.create()
    }

    @Test
    fun `is recorded to assign on view exactly once across the pages containing tile twelve`() {
        overrideProducts(TAXONOMY_PATH, productCount = 16)

        val assignedSettingNames = (1L..2L).flatMap {
            fetchFilteredComponents(TAXONOMY_PATH, pageNumber = it).settingNamesAssignedOnView()
        }

        assertThat(assignedSettingNames.filter { it == CATNAV_INFINITE_SCROLL_WEB_261014.name }).hasSize(1)
    }

    @Test
    fun `is not recorded to assign on view when the grid has fewer than twelve tiles`() {
        overrideProducts(TAXONOMY_PATH, productCount = 6)

        val response = fetchFilteredComponents(TAXONOMY_PATH, pageNumber = 1L)

        assertThat(response.layoutComponents!!.components).isNotEmpty()
        assertThat(response.settingNamesAssignedOnView()).doesNotContain(CATNAV_INFINITE_SCROLL_WEB_261014.name)
    }

    @Test
    fun `is not recorded to assign on view for a holiday hub`() {
        categoryTreeTestHelper.setupBrowseHubNodes()
        overrideProducts(FALL_SHOP, productCount = 16)

        val assignedSettingNames = (1L..2L).flatMap {
            val response = fetchFilteredComponents(FALL_SHOP, pageNumber = it)
            assertThat(response.layoutComponents!!.components).isNotEmpty()
            response.settingNamesAssignedOnView()
        }

        assertThat(assignedSettingNames).doesNotContain(CATNAV_INFINITE_SCROLL_WEB_261014.name)
    }

    @Test
    fun `is not recorded to assign on view for an empty grid`() {
        val response = fetchFilteredComponents(TAXONOMY_PATH, pageNumber = 1L)

        assertThat(response.paginationData!!.totalResults).isEqualTo(0)
        assertThat(response.settingNamesAssignedOnView()).doesNotContain(CATNAV_INFINITE_SCROLL_WEB_261014.name)
    }

    @Test
    fun `catnav redesign is recorded to assign on view once on a taxonomy page`() {
        overrideProducts(TAXONOMY_PATH, productCount = 6)

        val response = fetchFilteredComponents(TAXONOMY_PATH, pageNumber = 1L)

        assertThat(response.settingNamesAssignedOnView().filter { it == CATNAV_REDESIGN_XP_261120.name }).hasSize(1)
    }

    @Test
    fun `catnav redesign is recorded to assign on view once on a holiday hub`() {
        categoryTreeTestHelper.setupBrowseHubNodes()
        overrideProducts(FALL_SHOP, productCount = 6)

        val response = fetchFilteredComponents(FALL_SHOP, pageNumber = 1L)

        assertThat(response.settingNamesAssignedOnView().filter { it == CATNAV_REDESIGN_XP_261120.name }).hasSize(1)
    }

    @Test
    fun `catnav redesign is recorded to assign on view once on a brand-first page`() {
        val brandTokens = (1..3).map { testSetupHelper.createBrand(madeInCountry = Country.USA).token }
        searchServiceClient.overrideBrands(categoryPathIdentifier = TRENDING, brandTokens = brandTokens)

        val response = fetchFilteredComponents(TRENDING, pageNumber = 1L)

        assertThat(response.settingNamesAssignedOnView().filter { it == CATNAV_REDESIGN_XP_261120.name }).hasSize(1)
    }

    private fun fetchFilteredComponents(pathIdentity: String, pageNumber: Long): GetSDUIFilteredComponentsResponse =
        retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = pathIdentity,
            filterKeys = listOf(),
            pageNumber = pageNumber,
            pageSize = 10,
        )

    private fun overrideProducts(categoryPathIdentifier: String, productCount: Int) {
        val brand = testSetupHelper.createBrand(madeInCountry = Country.USA)
        val productTokens: List<Token<PRODUCT>> = (1..productCount).map {
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                taxonomyType = "Bomber Jacket - Women's",
                name = "CatNav infinite scroll product",
                categories = listOf("women", "women|apparel", "women|apparel|outerwear"),
            ).token
        }
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            results = productTokens,
        )
    }

    private fun GetSDUIFilteredComponentsResponse.settingNamesAssignedOnView(): List<String> =
        layoutComponents!!.components.flatMap { component ->
            component.onView.mapNotNull { it.assignSetting?.settingName }
        }
}
