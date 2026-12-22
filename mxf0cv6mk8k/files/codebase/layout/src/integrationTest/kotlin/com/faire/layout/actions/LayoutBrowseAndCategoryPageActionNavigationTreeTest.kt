package com.faire.layout.actions

import com.faire.category.navigation.NavigationTreeSetting
import com.faire.category.navigation.NavigationTreeSetting.APPAREL_RETAILERS_ON_CORE_TREE_XP_261117
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.RetailerUserTester
import com.faire.products.taxonomy.getCategoryTreeNodeOrNull
import com.faire.proto.data.NavigationCriteriaKey
import com.faire.proto.data.NavigationTree
import com.faire.proto.data.NavigationTree.NavigationTreeLink
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.CLOTHING_STORE
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val TEST_CRITERIA_KEY = NavigationCriteriaKey.NAVIGATION_TREE_TEST_SETTING_230313
private val TEST_SETTING = NavigationTreeSetting.NAVIGATION_TREE_TEST_SETTING_230313

/**
 * Mirrors (a representative subset of) the monolith's
 * `LayoutApiV2CategoryPageNavigationTreeTest`. Not ported 1:1 because layout's shared test
 * fixtures (`CategoriesTestScenario`/`CategoryTreeTestFixtures`) don't reproduce every piece
 * of monolith-only test infrastructure the original test relies on:
 * - The inverted "New Brands"/"New Products" virtual C1 root categories (monolith's
 *   `NewBrandsAndNewProductsTestScenario`) aren't built by any layout fixture; layout's
 *   `new_brands`/`new_products` navigation nodes are per-category child links, not a
 *   virtual root category.
 * - There's no layout equivalent of `SaleHubTestUtil` (sale hub flash-deal URL tests) or
 *   `InsiderTestUtil` (broader Insider benefit-model setup) yet.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class LayoutBrowseAndCategoryPageActionNavigationTreeTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var layoutBrowseAndCategoryPageAction: LayoutBrowseAndCategoryPageAction

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        settingsMutator.writeSingleValue(APPAREL_RETAILERS_ON_CORE_TREE_XP_261117, false)
        retailerUser = retailerUserTesterFactory.create()
    }

    private fun RetailerUserTester.getCategoryPageNavigationTree(navigationPath: String?): NavigationTree {
        return inSession {
            layoutBrowseAndCategoryPageAction.getCategoryPageNavigationTree(navigationPath)
        }
    }

    @Test
    fun `if navigation path is not passed in, will return empty navigation tree`() {
        val navigationTree = retailerUser.getCategoryPageNavigationTree(null)
        assertThat(navigationTree.navigationGroup).isEmpty()
    }

    @Test
    fun `if invalid navigation path is passed in, will return empty navigation tree`() {
        val navigationTree = retailerUser.getCategoryPageNavigationTree("does_not_exist")
        assertThat(navigationTree.navigationGroup).isEmpty()
    }

    @Test
    fun `if navigation path with no subcategories is passed in, will return empty navigation tree`() {
        // "Accessories" is a top-level category fixture with no subcategories or New Brands/New
        // Products child nodes.
        val navigationTree = retailerUser.getCategoryPageNavigationTree("accessories")
        assertThat(navigationTree.navigationGroup).isEmpty()
    }

    @Test
    fun `select c1 category`() {
        val navigationTree = retailerUser.getCategoryPageNavigationTree("jewelry")

        with(navigationTree.navigationGroup.flatMap { it.links }.findSelectedNavigationLink()) {
            assertThat(this).isNotNull()
            assertThat(this!!.name).isEqualTo("Jewelry")
            assertThat(selected).isTrue()
            assertThat(url).isEqualTo("/category/Jewelry")
        }
        // Only Jewelry's direct children are expanded; grandchildren (e.g. under Bracelets) are collapsed.
        assertThat(navigationTree.listTree()).contains(
            "Jewelry",
            "Jewelry > Bracelets",
        )
        assertThat(navigationTree.listTree()).doesNotContain("Jewelry > Bracelets > Charm")
    }

    @Test
    fun `select c2 category`() {
        val navigationTree = retailerUser.getCategoryPageNavigationTree("jewelry|bracelets")

        with(navigationTree.navigationGroup.flatMap { it.links }.findSelectedNavigationLink()) {
            assertThat(this).isNotNull()
            assertThat(this!!.name).isEqualTo("Bracelets")
            assertThat(selected).isTrue()
            assertThat(url).isEqualTo("/category/Jewelry/subcategory/Bracelets")
        }
        assertThat(navigationTree.listTree()).contains(
            "Jewelry",
            "Jewelry > Bracelets",
            "Jewelry > Bracelets > Charm",
        )
    }

    @Test
    fun `identifiers for assignment are returned for category nodes linked to criteria`() {
        val braceletsToken = testSetupHelper.serviceEventFixture.getCategoryTreeNodeOrNull("jewelry|bracelets")!!.token
        testSetupHelper.createCategoryNavigationCriteria(
            name = "TEST SETTING",
            description = "layout tests",
            criteriaKey = TEST_CRITERIA_KEY,
            expectedValue = "true",
            isDefault = false,
            linkedCategoryTreeNodeTokens = listOf(braceletsToken),
        )
        settingsMutator.writeSingleValue(TEST_SETTING, true)

        val navigationTree = retailerUser.getCategoryPageNavigationTree("jewelry")

        val braceletsLink = navigationTree.navigationGroup.flatMap { it.links }
            .flatMap { listOf(it) + it.children }
            .single { it.name == "Bracelets" }
        assertThat(braceletsLink.identifiersForAssignment).contains(TEST_SETTING.name)
    }

    @Test
    fun `prioritizes the selected C2 category over its siblings`() {
        // "Home Decor"'s C2 children are sorted alphabetically by default (sortByUniqueDisplayName), so
        // "Garden & Outdoor" (after "Bath", "Bedding") is never first by coincidence: moving it to the
        // front of its siblings is only possible via prioritization.
        val navigationPath = "Home Decor|Garden & Outdoor"

        val prioritizedOrder = retailerUser.getCategoryPageNavigationTree(navigationPath).topLevelChildNames()

        assertThat(prioritizedOrder).containsExactly("Garden & Outdoor", "New Brands", "New Products", "Bestsellers", "Bath", "Bedding")
    }

    @Test
    fun `prioritizes the selected C3 category and its C2 ancestor over their siblings`() {
        // Apparel categories are only visible to retailers in the APPAREL user group.
        testSetupHelper.createStyleQuiz(retailerToken = retailerUser.token, storeType = CLOTHING_STORE.value)

        // "Apparel"'s C2 children are sorted alphabetically by default, so "Women" (after "Men") is
        // never first by coincidence. Likewise "Outerwear" (after "Activewear", "Jeans") is never
        // first among Women's C3 children by coincidence either.
        val navigationPath = "Apparel|Women|Outerwear"

        val navigationTree = retailerUser.getCategoryPageNavigationTree(navigationPath)
        val prioritizedC2Order = navigationTree.topLevelChildNames()
        val prioritizedC3Order = navigationTree.childNamesOf("Women")

        // C2 level: the ancestor "Women" is prioritized to the front of its siblings under Apparel,
        // even though "Women" is not the directly selected category.
        assertThat(prioritizedC2Order).containsExactly("Women", "New Brands", "New Products", "Bestsellers", "Men")

        // C3 level: the selected leaf "Outerwear" is prioritized to the front of its siblings under Women.
        assertThat(prioritizedC3Order).containsExactly("Outerwear", "New Brands", "New Products", "Bestsellers", "Activewear", "Jeans")
    }

    @Test
    fun `apparel retailer navigates core apparel paths instead of the apparel tree in treatment`() {
        settingsMutator.writeSingleValue(APPAREL_RETAILERS_ON_CORE_TREE_XP_261117, true)
        testSetupHelper.createStyleQuiz(retailerToken = retailerUser.token, storeType = CLOTHING_STORE.value)

        assertThat(retailerUser.getCategoryPageNavigationTree("Apparel|Women|Outerwear").navigationGroup).isEmpty()

        val navigationTree = retailerUser.getCategoryPageNavigationTree("Women|Apparel|Outerwear")
        with(navigationTree.navigationGroup.flatMap { it.links }.findSelectedNavigationLink()) {
            assertThat(this).isNotNull()
            assertThat(this!!.name).isEqualTo("Outerwear")
        }
        assertThat(navigationTree.listTree()).contains("Women > Apparel > Outerwear")
    }

    private fun NavigationTree.topLevelChildNames(): List<String> {
        return navigationGroup.single().links.single().children.map { it.name.orEmpty() }
    }

    private fun NavigationTree.childNamesOf(name: String): List<String> {
        return navigationGroup.flatMap { it.links }
            .flatMap { listOf(it) + it.children }
            .single { it.name == name }
            .children.map { it.name.orEmpty() }
    }

    private fun NavigationTree.listTree(): List<String> {
        return navigationGroup.flatMap { it.links }.flatMap { it.listNames() }
    }

    private fun NavigationTreeLink.listNames(prefix: String = ""): List<String> {
        val fullName = if (prefix.isEmpty()) name.orEmpty() else "$prefix > $name"
        return listOf(fullName) + children.flatMap { it.listNames(fullName) }
    }

    private fun List<NavigationTreeLink>.findSelectedNavigationLink(): NavigationTreeLink? {
        for (link in this) {
            if (link.selected == true) return link
            val found = link.children.findSelectedNavigationLink()
            if (found != null) return found
        }
        return null
    }
}
