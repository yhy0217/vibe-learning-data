package com.faire.layout.search

import com.faire.address.Country
import com.faire.address.Country.GBR
import com.faire.brands.BrandEvent
import com.faire.category.NavigationTreeTestFixtures
import com.faire.category.navigation.NavigationTreeSetting.NAVIGATION_TREE_TEST_SETTING_230313
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.search.CategoryRedirectCache
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.proto.data.NavigationCriteriaKey
import com.faire.proto.data.NavigationTreeNode.NodeContentType.CURATED_BRAND_LIST
import com.faire.proto.data.NavigationTreeNode.NodeContentType.PRODUCT
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class LayoutCategoryRedirectCacheTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var categoryRedirectCache: CategoryRedirectCache

    private lateinit var seasonalBrands: List<BrandEvent>

    @BeforeEach
    fun setup() {
        seasonalBrands = listOf(0..5).map {
            testSetupHelper.createBrand(score = 10)
        }
        setupNavigationNodes()
    }

    @Test
    fun `getRedirectionLink returns valid seasonal category mapping`() {
        setupNavigationNodes()
        val expectedCategoryPathIdentifier = "spooky_halloween"
        with(getRedirectionLink("halloween", LocaleKey.ENGLISH)!!) {
            assertThat(name).isEqualTo("Spooky Halloween")
            assertThat(urlId).isEqualTo("Spooky Halloween")
            assertThat(categoryPathIdentifier).isEqualTo(expectedCategoryPathIdentifier)
        }
    }

    @Test
    fun `getRedirectionLink returns valid navigation node category mapping`() {
        setupNavigationNodes()
        with(getRedirectionLink("holiday", LocaleKey.ENGLISH)!!) {
            assertThat(name).isEqualTo("Holiday Hub")
            assertThat(urlId).isEqualTo("holiday")
            assertThat(categoryPathIdentifier).isEqualTo("holiday_c1")
        }

        // Search should match regardless of query's uppercase/lowercase.
        with(getRedirectionLink("Valentine's Day", LocaleKey.ENGLISH)!!) {
            assertThat(name).isEqualTo("Valentine's Day")
            assertThat(urlId).isEqualTo("valentines")
            assertThat(categoryPathIdentifier).isEqualTo("holiday_c1|valentines_day")
        }
    }

    @Test
    fun `getRedirectionLink returns null for query with no mapping`() {
        assertThat(getRedirectionLink("easter", LocaleKey.ENGLISH)).isNull()
    }

    @Test
    fun `getRedirectionLink returns null for non-English locales`() {
        assertThat(getRedirectionLink("halloween", LocaleKey.SPANISH)).isNull()
        assertThat(getRedirectionLink("holiday", LocaleKey.SPANISH)).isNull()
        assertThat(getRedirectionLink("Valentine's Day", LocaleKey.FRENCH)).isNull()
    }

    @Test
    fun `getRedirectionLink returns null if seasonal category isn't viewable to the user`() {
        // halloween seasonal node is restricted to USA, so use a British retailer session.
        assertThat(
            getRedirectionLink("halloween", LocaleKey.ENGLISH, retailerUserTesterFactory.create(country = GBR)),
        ).isNull()
    }

    @Test
    fun `getRedirectionLink returns null if navigation node isn't viewable to the user`() {
        settingsMutator.writeSingleValue(NAVIGATION_TREE_TEST_SETTING_230313, false)
        // These two nodes are both restricted to only show when NAVIGATION_TREE_TEST_SETTING_230313 is true.
        assertThat(getRedirectionLink("holiday", LocaleKey.ENGLISH)).isNull()
        assertThat(getRedirectionLink("Valentine's Day", LocaleKey.ENGLISH)).isNull()
    }

    private fun getRedirectionLink(
        query: String,
        locale: LocaleKey,
        retailerUserTester: RetailerUserTester = retailerUserTesterFactory.create(),
    ): CategoryRedirectCache.UrlIdWithName? {
        return retailerUserTester.inSession { categoryRedirectCache.getRedirectionLink(query, locale) }
    }

    private fun setupNavigationNodes() {
        val halloweenNavNode = testSetupHelper.createNavigationTreeNode(
            nodeContentType = CURATED_BRAND_LIST,
            brandTokens = seasonalBrands.mapToSet { it.token },
            displayName = "Spooky Halloween",
            filters = setOf(),
            pathIdentifier = "spooky_halloween",
            redirectKeywords = setOf("halloween", "spooky"),
        )
        testSetupHelper.createCategoryNavigationCriteria(
            name = "Test Criteria",
            description = "Test",
            criteriaKey = NavigationCriteriaKey.GEO_RESTRICTION_VISIBILITY,
            expectedValue = Country.USA.name,
            isDefault = false,
            linkedNavigationTreeNodeTokens = listOf(halloweenNavNode.token),
        )

        // Create top-level and 2nd-level navigation nodes
        val c1NavigationNodeToken = testSetupHelper.createNavigationTreeNode(
            nodeContentType = PRODUCT,
            pathIdentifier = "holiday_c1",
            displayName = "Holiday Hub",
            urlId = "holiday",
            layoutOrder = NavigationTreeTestFixtures.LayoutOrder.maxLayoutNumber() + 1,
            filters = setOf(),
            redirectKeywords = setOf("christmas", "hanukkah", "kwanzaa", "holiday", "hub"),
        ).token
        testSetupHelper.createNavigationTreeNode(
            parentNavigationNodeToken = c1NavigationNodeToken,
            nodeContentType = PRODUCT,
            pathIdentifier = "holiday_c1|valentines_day",
            displayName = "Valentine's Day",
            urlId = "valentines",
            layoutOrder = NavigationTreeTestFixtures.LayoutOrder.maxLayoutNumber() + 1,
            filters = setOf(),
            redirectKeywords = setOf("valentine's", "valentines", "day", "valentine's day"),
        )

        settingsMutator.writeSingleValue(NAVIGATION_TREE_TEST_SETTING_230313, true)

        testSetupHelper.createCategoryNavigationCriteria(
            name = "Test Criteria",
            description = "Test",
            criteriaKey = NavigationCriteriaKey.NAVIGATION_TREE_TEST_SETTING_230313,
            expectedValue = "true",
            isDefault = true,
            // Link to C1, but C2 should also inherit the parent's visiblity.
            linkedNavigationTreeNodeTokens = listOf(c1NavigationNodeToken),
        )
    }
}
