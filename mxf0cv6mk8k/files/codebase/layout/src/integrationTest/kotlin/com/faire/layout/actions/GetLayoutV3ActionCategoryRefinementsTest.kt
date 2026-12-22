package com.faire.layout.actions

import com.faire.category.NavigationTreeTestFixtures.NavigationNode
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.FilterSection
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.data.NavigationTreeNode.NodeContentType
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RefinementPill
import com.faire.proto.data.RefinementSection
import com.faire.proto.data.WebClientSize
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SearchFilterKeys
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class GetLayoutV3ActionCategoryRefinementsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()

        // "home_living|bedding" is a product-based category, so refinement requests route through the
        // product cat-nav RPC. Seed it in the navigation tree so apiGetCategoryPageSDUIRefinements resolves
        // it as product-based rather than falling back to the brand cat-nav path.
        testSetupHelper.createNavigationTreeNodes(
            listOf(
                NavigationNode(
                    node = NavigationTreeNode(
                        pathIdentifier = "home_living|bedding",
                        displayName = "Bedding",
                        nodeContentType = NodeContentType.PRODUCT,
                        layoutOrder = 0,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `forwards navigation path and filter keys to the cat nav filter sections RPC`() {
        retailerUser.getCategoryPageSDUIRefinements(
            navigationPath = "home_living|bedding",
            filterKeys = listOf(SearchFilterKeys.TOP_SHOP_KEY),
        )

        with(searchServiceClient.getPreviousCatNavFilterSectionsRequest()!!) {
            assertThat(categoryPathIdentifier).isEqualTo("home_living|bedding")
            assertThat(filterKeys).containsExactly(SearchFilterKeys.TOP_SHOP_KEY)
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
        }
    }

    @Test
    fun `returns refinement sections in menu and pills in bar`() {
        val refinementSections = listOf(
            RefinementSection(
                singleSelect = RefinementSection.SingleSelect(),
                fieldName = FilterSection.FieldName.WHOLESALE_PRICE,
                displayHeader = "Price",
            ),
        )
        val containerPills = listOf(
            RefinementPill(
                toggle = RefinementPill.Toggle(
                    key = "top_shop",
                    displayName = "Top Shop",
                    state = RefinementPill.State.NOT_SELECTED,
                ),
                fieldName = FilterSection.FieldName.TOP_SHOP,
            ),
        )

        searchServiceClient.overrideFilterSectionsForCategory(
            categoryPathIdentifier = "home_living|bedding",
            filterSections = listOf(),
            refinementContainer = RefinementContainer(
                refinementSections = refinementSections,
                refinementPills = containerPills,
            ),
        )

        val response = retailerUser.getCategoryPageSDUIRefinements(navigationPath = "home_living|bedding")

        // Pills appear in the bar and are prepended to the menu as a QUICK_TOGGLES pill list (mobile/tablet),
        // followed by the refinement sections.
        assertThat(response.bar!!.refinementPills).isEqualTo(containerPills)
        val firstSection = response.menu!!.sections.first()
        assertThat(firstSection.fieldName).isEqualTo(FilterSection.FieldName.QUICK_TOGGLES)
        assertThat(firstSection.refinementPillList!!.refinementPills).isEqualTo(containerPills)
        assertThat(firstSection.viewports).containsExactly(WebClientSize.MOBILE, WebClientSize.TABLET)
        assertThat(response.menu!!.sections.drop(1)).isEqualTo(refinementSections)
    }

    @Test
    fun `returns empty menu and bar when the category has no refinements`() {
        val response = retailerUser.getCategoryPageSDUIRefinements(navigationPath = "home_living|bedding")

        assertThat(response.menu!!.sections).isEmpty()
        assertThat(response.bar!!.refinementPills).isEmpty()
        assertThat(response.selectedKeyCount).isEqualTo(0)
    }
}
