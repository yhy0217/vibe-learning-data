package com.faire.layout.actions

import com.faire.address.Country
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.brand.updateShopPreferences
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.createProductGeoRestriction
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.data.provider.DataProviderTester
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.brand_page.BrandCatnavNodeImageDynamoBackedDataProvider
import com.faire.layout.services.BrandPageNavigationNode
import com.faire.layout.services.BrandPageNavigationNode.NodeType.ABOUT
import com.faire.layout.services.BrandPageNavigationNode.NodeType.COLLECTIONS
import com.faire.layout.services.BrandPageNavigationNode.NodeType.PREVIOUSLY_ORDERED
import com.faire.layout.services.BrandPageNavigationNode.NodeType.PRODUCT_RESULTS
import com.faire.layout.services.GetBrandCategoryNavigationResponse
import com.faire.layout.services.NavigationSection
import com.faire.layout.services.NavigationSection.SectionType
import com.faire.layout.users.RetailerUserTester
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.proto.data.BrandPageCategoryNavigationNode
import com.faire.proto.data.GetBrandPageCategoryNavigationDataRequest
import com.faire.proto.data.GetBrandPageCategoryNavigationDataResponse
import com.faire.proto.data.Image
import com.faire.proto.data.OrderItem
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ResultsSubsetCount
import com.faire.proto.data.SearchMakerProductsRequest.ClientSize
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SearchFilterKeys.NEW_ARRIVALS_KEY
import com.faire.search.filters.brands.ResultsSubsetKeys
import com.faire.search.settings.BrandPageCategoryNavigationUxSetting.BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514
import com.faire.search.settings.BrandPageHideCategoryFiltersAfterSearchXpSetting.BRAND_PAGE_HIDE_CATEGORY_FILTERS_AFTER_SEARCH_XP_261203
import com.faire.search.settings.BrandPageHideFiltersForSmallCatalogsXpSetting.BRAND_PAGE_HIDE_FILTERS_FOR_SMALL_CATALOGS_XP_261203
import com.faire.search.settings.BrandPageNewTabDateSectionsEnabledSetting.BRAND_PAGE_NEW_TAB_DATE_SECTIONS_ENABLED_261104
import com.faire.search.settings.BrandPageNewTabDateSectionsXpSetting.BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104
import com.faire.search.settings.BrandPagePreorderTabSetting.BRAND_PAGE_PREORDER_TAB_261026
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource

private const val PREORDER_TAB_KEY = "category:Preorder"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class GetLayoutV3BrandPageCategoryNavigationActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var brandCatnavNodeImageProvider: BrandCatnavNodeImageDynamoBackedDataProvider

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun beforeEach() {
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_SDUI_ENABLED_260706, false)
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
    }

    @Test
    fun `maps special categories from search into the Featured section`() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(
                    filterKey = "category:All Products",
                    displayName = "All Products",
                    productCount = 5L,
                ),
                BrandPageCategoryNavigationNode(
                    filterKey = "category:bestsellers",
                    displayName = "Bestsellers",
                    productCount = 3L,
                ),
                BrandPageCategoryNavigationNode(
                    filterKey = "category:sale",
                    displayName = "Sale",
                    productCount = 1L,
                ),
            ),
        )

        // Mobile so the Featured section contains only the special categories (no desktop-only About node).
        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.MOBILE,
        )

        val featured = response.sections.single()
        with(featured) {
            assertThat(displayName).isEqualTo("Featured")
            assertThat(sectionType).isEqualTo(SectionType.FEATURED)
            assertThat(nodes.map { it.key })
                .containsExactly("category:All Products", "category:bestsellers", "category:sale")
            assertThat(nodes.map { it.displayName })
                .containsExactly("All Products", "Bestsellers", "Sale")
            assertThat(nodes.map { it.nodeType }).containsOnly(PRODUCT_RESULTS)
            assertThat(nodes.map { it.isFilterable }).containsOnly(true)
            assertThat(nodes.map { it.renderAsShortcut }).containsOnly(false)
            // Per-node product counts come straight from the RPC as the raw count.
            assertThat(nodes.map { it.resultCountText })
                .containsExactly("5", "3", "1")
        }
    }

    @Test
    fun `builds Featured, Preorder, and Available to ship sections in order, nesting the full subtree on desktop`() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
            ),
            preorderCategories = listOf(
                BrandPageCategoryNavigationNode(
                    filterKey = "category:preorder:fall_2025",
                    displayName = "Fall 2025",
                    productCount = 6L,
                    children = listOf(
                        BrandPageCategoryNavigationNode(filterKey = "category:preorder:fall_2025|women|apparel_2", displayName = "Apparel", productCount = 6L),
                    ),
                ),
            ),
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(
                    filterKey = "category:women|apparel_2",
                    displayName = "Apparel",
                    productCount = 7L,
                    children = listOf(
                        BrandPageCategoryNavigationNode(
                            filterKey = "category:women|apparel_2|jeans",
                            displayName = "Jeans",
                            productCount = 4L,
                            // Grandchild proves the full subtree is nested on desktop, not just one level.
                            children = listOf(
                                BrandPageCategoryNavigationNode(filterKey = "category:women|apparel_2|jeans|taxonomy_type:Skinny", displayName = "Skinny", productCount = 1L),
                            ),
                        ),
                    ),
                ),
                BrandPageCategoryNavigationNode(filterKey = "category:home_living|bath", displayName = "Bath", productCount = 2L),
            ),
        )

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
        )

        assertThat(response.sections.map { it.displayName }).containsExactly("Featured", "Preorder", "Available to ship")
        val (featured, preorder, availableToShip) = response.sections
        assertThat(response.sections.map { it.sectionType })
            .containsExactly(SectionType.FEATURED, SectionType.PREORDER, SectionType.AVAILABLE_TO_SHIP)

        // Desktop appends the About meta node last in Featured, after the special categories.
        assertThat(featured.nodes.map { it.key }).containsExactly("category:All Products", "about")
        with(featured.nodes.single { it.key == "about" }) {
            assertThat(nodeType).isEqualTo(ABOUT)
            assertThat(displayName).isEqualTo("About")
            assertThat(resultCountText).isNull()
            assertThat(children).isEmpty()
            // About is not a shortcut.
            assertThat(renderAsShortcut).isFalse()
        }

        // Preorder season node carries its count and nests its child categories on desktop.
        with(preorder) {
            assertThat(nodes.map { it.key }).containsExactly("category:preorder:fall_2025")
            assertThat(nodes.single().resultCountText).isEqualTo("6")
            assertThat(nodes.single().children.map { it.key }).containsExactly("category:preorder:fall_2025|women|apparel_2")
            // Preorder seasons are shortcuts; their child categories are not.
            assertThat(nodes.single().renderAsShortcut).isTrue()
            assertThat(nodes.single().children.single().renderAsShortcut).isFalse()
        }

        with(availableToShip) {
            // Desktop leads with All Products, then one node per C2, each with its own count.
            assertThat(nodes.map { it.key })
                .containsExactly("category:All Products", "category:women|apparel_2", "category:home_living|bath")
            assertThat(nodes.map { it.resultCountText }).containsExactly("9", "7", "2")
            assertThat(nodes.map { it.nodeType }).containsOnly(PRODUCT_RESULTS)
            // ATS C2 nodes are shortcuts; the leading All Products node and deeper nodes (C3, C4) are not.
            assertThat(nodes.map { it.renderAsShortcut }).containsExactly(false, true, true)

            // Desktop nests the full child subtree (C2 -> C3 -> C4).
            val jeansNode = nodes.single { it.key == "category:women|apparel_2" }.children.single()
            assertThat(jeansNode.key).isEqualTo("category:women|apparel_2|jeans")
            assertThat(jeansNode.resultCountText).isEqualTo("4")
            assertThat(jeansNode.isFilterable).isTrue()
            assertThat(jeansNode.children.map { it.key }).containsExactly("category:women|apparel_2|jeans|taxonomy_type:Skinny")
            // C3 and its C4 grandchild are not shortcuts.
            assertThat(jeansNode.renderAsShortcut).isFalse()
            assertThat(jeansNode.children.single().renderAsShortcut).isFalse()
            // A C2 with no children stays empty.
            assertThat(nodes.single { it.key == "category:home_living|bath" }.children).isEmpty()
        }
    }

    @Test
    fun `labels the category section as Categories when the brand has no preorder`() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 5L),
            ),
            // No preorderCategories -> the category section drops the "Available to ship" framing.
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:women|apparel_2", displayName = "Apparel", productCount = 7L),
            ),
        )

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
        )

        // No Preorder section; the category section is labeled "Categories" but keeps the AVAILABLE_TO_SHIP type.
        assertThat(response.sections.map { it.displayName }).containsExactly("Featured", "Categories")
        assertThat(response.sections.map { it.sectionType })
            .containsExactly(SectionType.FEATURED, SectionType.AVAILABLE_TO_SHIP)
        assertThat(response.isCategoryRailAvailable).isTrue()
        assertThat(response.isCategoryRailClosedByDefault).isTrue()
        assertThat(response.settingsToAssignOnCategoryRailView)
            .containsExactly(BRAND_PAGE_HIDE_FILTERS_FOR_SMALL_CATALOGS_XP_261203.name)
        settingAssignmentRecorder.assertNoAssignments(BRAND_PAGE_HIDE_FILTERS_FOR_SMALL_CATALOGS_XP_261203)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `assigns the hide-rail XP on rail view for a desktop search and closes the rail in treatment`(
        isTreatment: Boolean,
    ) {
        assignAllRetailersToHideRailXp(isTreatment)
        stubAllProductsWithCategories()

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
            query = "chairs",
        )

        assertThat(response.isCategoryRailAvailable).isTrue()
        assertThat(response.isCategoryRailClosedByDefault).isEqualTo(isTreatment)
        assertThat(response.settingsToAssignOnCategoryRailView)
            .containsExactly(BRAND_PAGE_HIDE_CATEGORY_FILTERS_AFTER_SEARCH_XP_261203.name)
        settingAssignmentRecorder.assertNoAssignments(BRAND_PAGE_HIDE_CATEGORY_FILTERS_AFTER_SEARCH_XP_261203)
    }

    @Test
    fun `assigns the small-catalog XP instead of the hide-rail XP when there is no query`() {
        assignAllRetailersToHideRailXp(isTreatment = true)
        stubAllProductsWithCategories()

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
            query = " ",
        )

        assertThat(response.isCategoryRailAvailable).isTrue()
        assertThat(response.settingsToAssignOnCategoryRailView)
            .containsExactly(BRAND_PAGE_HIDE_FILTERS_FOR_SMALL_CATALOGS_XP_261203.name)
    }

    @Test
    fun `sets shouldShowVerticalImage when the brand has vertical imagery enabled`() {
        serviceEventFixture.updateShopPreferences(brand.token, shouldShowVerticalImage = true)
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 5L),
            ),
        )

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.MOBILE,
        )

        assertThat(response.shouldShowVerticalImage).isTrue()
    }

    @Test
    fun `does not set shouldShowVerticalImage when the brand has vertical imagery disabled`() {
        // createBrand seeds ShopPreferences with shouldShowVerticalImage = false.
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 5L),
            ),
        )

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.MOBILE,
        )

        assertThat(response.shouldShowVerticalImage).isFalse()
    }

    @ParameterizedTest
    @EnumSource(value = ClientSize::class, names = ["DESKTOP", "MOBILE"])
    fun `includes Previously Ordered after All Products when the retailer has a delivered order`(clientSize: ClientSize) {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
                BrandPageCategoryNavigationNode(filterKey = "category:bestsellers", displayName = "Bestsellers", productCount = 3L),
            ),
        )
        seedDeliveredOrdersFromBrand(productCount = 2)

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = clientSize,
        )

        // Previously Ordered renders right after All Products and before the remaining special categories
        val featured = response.sections.single()
        assertThat(featured.nodes.map { it.key })
            .containsSequence("category:All Products", "previously_ordered", "category:bestsellers")
        with(featured.nodes.single { it.key == "previously_ordered" }) {
            assertThat(nodeType).isEqualTo(PREVIOUSLY_ORDERED)
            assertThat(displayName).isEqualTo("Previously ordered")
            assertThat(resultCountText).isEqualTo("2")
            assertThat(children).isEmpty()
            assertThat(renderAsShortcut).isFalse()
            assertThat(image).isNotNull()
        }
    }

    @Test
    fun `badges the New tab and assigns the XP on it in treatment`() {
        stubNewArrivalsNavigation(weeklyCount = 150L)

        val response = getNewArrivalsNavigation(xp = true)

        with(response.newArrivalsNode()) {
            assertThat(badgeText).isEqualTo("99+")
            assertThat(badgeCount).isEqualTo(150L)
            assertThat(settingsToAssignOnView).containsExactly(BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104.name)
            assertThat(resultCountText).isEqualTo("20")
            assertThat(displayName).isEqualTo("New")
        }
        val others = response.sections.single().nodes.filter { it.key != NEW_ARRIVALS_KEY }
        assertThat(others.map { it.key }).containsExactly("category:All Products", "category:bestsellers")
        assertThat(others.map { it.badgeText }).containsOnlyNulls()
        assertThat(others.map { it.badgeCount }).containsOnlyNulls()
        assertThat(others.map { it.settingsToAssignOnView }).containsOnly(listOf())
    }

    @Test
    fun `assigns the XP on the New tab without a badge in control`() {
        stubNewArrivalsNavigation(weeklyCount = 5L)

        val response = getNewArrivalsNavigation(xp = false)

        with(response.newArrivalsNode()) {
            assertThat(badgeText).isNull()
            assertThat(badgeCount).isNull()
            assertThat(settingsToAssignOnView).containsExactly(BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104.name)
        }
    }

    @Test
    fun `omits Previously Ordered when the retailer has no delivered order from this brand`() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
            ),
        )

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
        )

        assertThat(response.sections.single().nodes.map { it.key }).doesNotContain("previously_ordered")
    }

    @Test
    fun `orders Previously Ordered then Collections after All Products on web, each with its count`() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
                BrandPageCategoryNavigationNode(filterKey = "category:bestsellers", displayName = "Bestsellers", productCount = 3L),
            ),
        )
        seedDeliveredOrdersFromBrand(productCount = 2)
        repeat(3) { seedPublishedCollectionWithProduct() }

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.MOBILE,
        )

        val featured = response.sections.single()
        assertThat(featured.nodes.map { it.key })
            .containsExactly("category:All Products", "previously_ordered", "collections", "category:bestsellers")
        with(featured.nodes.single { it.key == "collections" }) {
            assertThat(nodeType).isEqualTo(COLLECTIONS)
            assertThat(displayName).isEqualTo("Collections")
            // Count of the brand's published, non-empty, visible collections.
            assertThat(resultCountText).isEqualTo("3")
            assertThat(children).isEmpty()
            assertThat(renderAsShortcut).isFalse()
        }
    }

    @Test
    fun `orders Collections after the other special categories on the mobile apps`() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
                BrandPageCategoryNavigationNode(filterKey = "category:bestsellers", displayName = "Bestsellers", productCount = 3L),
                BrandPageCategoryNavigationNode(filterKey = "category:sale", displayName = "Sale", productCount = 1L),
            ),
        )
        seedDeliveredOrdersFromBrand(productCount = 2)
        seedPublishedCollectionWithProduct()

        val response = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getBrandPageCategoryNavigation(
                brandToken = brand.token,
                clientSize = ClientSize.MOBILE,
            )
        }

        assertThat(response.sections.single().nodes.map { it.key }).containsExactly(
            "category:All Products",
            "previously_ordered",
            "category:bestsellers",
            "category:sale",
            "collections",
        )
    }

    @Test
    fun `omits Collections when the brand has no visible published collection`() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
            ),
        )

        testSetupHelper.createProductBasedCollection(brandToken = brand.token, state = ProductBasedCollectionState.DRAFT)
        testSetupHelper.createProductBasedCollection(brandToken = brand.token, state = ProductBasedCollectionState.PUBLISHED)
        seedPublishedCollectionWithProduct(productLifecycleState = Product.LifecycleState.UNPUBLISHED)

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.MOBILE,
        )

        assertThat(response.sections.single().nodes.map { it.key }).doesNotContain("collections")
    }

    @Test
    fun `Collections node image comes from a visible collection, never one hidden by geo restriction`() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
            ),
        )
        val restrictedImageToken = Token.generate<IMAGE>()
        val visibleImageToken = Token.generate<IMAGE>()
        // Created first so it would win any ordering tie-break, if visibility weren't enforced.
        seedPublishedCollectionWithImage(restrictedImageToken, isGeoRestrictedForRetailer = true)
        seedPublishedCollectionWithImage(visibleImageToken)

        val response = retailerUser.getBrandPageCategoryNavigation(brandToken = brand.token, clientSize = ClientSize.MOBILE)

        with(response.sections.single().nodes.single { it.key == "collections" }) {
            // The geo-restricted collection has no surviving items, so only the visible one is counted...
            assertThat(resultCountText).isEqualTo("1")
            // ...and its image never leaks onto the node.
            assertThat(image?.token).isEqualTo(visibleImageToken.id)
        }
    }

    @Test
    fun `nests the full child subtree on mobile, matching desktop`() {
        stubNavigationData(
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(
                    filterKey = "category:women|apparel_2",
                    displayName = "Apparel",
                    productCount = 7L,
                    children = listOf(
                        BrandPageCategoryNavigationNode(
                            filterKey = "category:women|apparel_2|jeans",
                            displayName = "Jeans",
                            productCount = 4L,
                            children = listOf(
                                BrandPageCategoryNavigationNode(filterKey = "category:women|apparel_2|jeans|taxonomy_type:Skinny", displayName = "Skinny", productCount = 1L),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.MOBILE,
        )

        // Mobile nests the full subtree (C2 -> C3 -> C4), just like desktop.
        val availableToShip = response.sections.single()
        with(availableToShip.nodes.single()) {
            assertThat(key).isEqualTo("category:women|apparel_2")
            val c3 = children.single()
            assertThat(c3.key).isEqualTo("category:women|apparel_2|jeans")
            assertThat(c3.children.single().key).isEqualTo("category:women|apparel_2|jeans|taxonomy_type:Skinny")
        }
    }

    @Test
    fun `returns empty sections on mobile when search returns no navigation data`() {
        // No stub registered -> TestSearchServiceClient returns an empty response (safeExecute fallback path).
        // Mobile has no About node, so there are no sections at all.
        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.MOBILE,
        )

        assertThat(response.sections).isEmpty()
    }

    @Test
    fun `selects the default All Products node when no categoryKey is provided`() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
                BrandPageCategoryNavigationNode(filterKey = "category:bestsellers", displayName = "Bestsellers", productCount = 3L),
            ),
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:women|apparel_2", displayName = "Apparel", productCount = 7L),
            ),
        )

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
        )

        // Featured and the desktop category list each carry an All Products node under the same filter key,
        // so both render as the active node.
        assertThat(response.selectedNodeKeys())
            .containsExactly("category:All Products", "category:All Products")
    }

    @Test
    fun `marks the node matching categoryKey as selected`() {
        stubNavigationData(
            categoryKey = "category:women|apparel_2",
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
            ),
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:women|apparel_2", displayName = "Apparel", productCount = 7L),
            ),
        )

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
            selectedCategoryKey = "category:women|apparel_2",
        )

        assertThat(response.selectedNodeKeys()).containsExactly("category:women|apparel_2")
    }

    @Test
    fun `overrides selection to All Products when a query accompanies a category`() {
        stubNavigationData(
            categoryKey = "category:women|apparel_2",
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
            ),
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:women|apparel_2", displayName = "Apparel", productCount = 7L),
            ),
        )

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
            selectedCategoryKey = "category:women|apparel_2",
            query = "chairs",
        )

        assertThat(response.selectedNodeKeys())
            .containsExactly("category:All Products", "category:All Products")
    }

    @Test
    fun `leads the Categories section with All Products and its count on desktop`() {
        stubAllProductsWithCategories()

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
        )

        assertThat(response.categorySection().displayName).isEqualTo("Categories")
        assertThat(response.categoryNodeKeys())
            .containsExactly("category:All Products", "category:women|apparel_2", "category:home_living|bath")
        with(response.categorySection().nodes.first()) {
            assertThat(displayName).isEqualTo("All Products")
            assertThat(resultCountText).isEqualTo("9")
            assertThat(nodeType).isEqualTo(PRODUCT_RESULTS)
            assertThat(isFilterable).isTrue()
            // Unlike the C2 nodes beside it, All Products is not a shortcut.
            assertThat(renderAsShortcut).isFalse()
            assertThat(children).isEmpty()
        }
        // Featured still leads with its own All Products node.
        assertThat(response.sections.single { it.sectionType == SectionType.FEATURED }.nodes.map { it.key })
            .containsSequence("category:All Products", "category:bestsellers")
    }

    @Test
    fun `leads Available to ship, not Preorder, with All Products when the brand has preorder`() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
            ),
            preorderCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:preorder:fall_2025", displayName = "Fall 2025", productCount = 6L),
            ),
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:women|apparel_2", displayName = "Apparel", productCount = 7L),
            ),
        )

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
        )

        assertThat(response.categorySection().displayName).isEqualTo("Available to ship")
        assertThat(response.categoryNodeKeys())
            .containsExactly("category:All Products", "category:women|apparel_2")
        assertThat(response.sections.single { it.sectionType == SectionType.PREORDER }.nodes.map { it.key })
            .containsExactly("category:preorder:fall_2025")
    }

    @Test
    fun `drops the Preorder seasons on mobile when the Preorder tab is on`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_PREORDER_TAB_261026, true)
        stubAllProductsWithSeasonsAndCategories()

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.MOBILE,
        )

        assertThat(response.sections.map { it.sectionType })
            .containsExactly(SectionType.FEATURED, SectionType.AVAILABLE_TO_SHIP)
        assertThat(response.categorySection().displayName).isEqualTo("Categories")
    }

    @Test
    fun `keeps the Preorder seasons on desktop when the Preorder tab is on`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_PREORDER_TAB_261026, true)
        stubAllProductsWithSeasonsAndCategories()

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
        )

        assertThat(response.sections.single { it.sectionType == SectionType.PREORDER }.nodes.map { it.key })
            .containsExactly("category:preorder:fall_2025")
        assertThat(response.categorySection().displayName).isEqualTo("Available to ship")
    }

    @Test
    fun `keeps the Preorder seasons on mobile when the Preorder tab is off`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_PREORDER_TAB_261026, false)
        stubAllProductsWithSeasonsAndCategories()

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.MOBILE,
        )

        assertThat(response.sections.single { it.sectionType == SectionType.PREORDER }.nodes.map { it.key })
            .containsExactly("category:preorder:fall_2025")
        assertThat(response.categorySection().displayName).isEqualTo("Available to ship")
    }

    @Test
    fun `leads the desktop category section with the scoped tab as an All Products row`() {
        stubCategoriesScopedToPreorderTab(scopedTabKey = PREORDER_TAB_KEY)

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
            selectedCategoryKey = PREORDER_TAB_KEY,
        )

        assertThat(response.categoryNodeKeys()).containsExactly(PREORDER_TAB_KEY, "$PREORDER_TAB_KEY|women|apparel_2")
        with(response.categorySection().nodes.first()) {
            assertThat(displayName).isEqualTo("All Products")
            assertThat(resultCountText).isEqualTo("4")
        }
        assertThat(response.selectedNodeKeys()).containsExactly(PREORDER_TAB_KEY, PREORDER_TAB_KEY)
    }

    @Test
    fun `keeps the All Products leading row on desktop when the scoped tab is not a special category`() {
        stubCategoriesScopedToPreorderTab(scopedTabKey = "category:unknown_tab")

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.DESKTOP,
            selectedCategoryKey = PREORDER_TAB_KEY,
        )

        assertThat(response.categoryNodeKeys())
            .containsExactly("category:All Products", "$PREORDER_TAB_KEY|women|apparel_2")
        with(response.categorySection().nodes.first()) {
            assertThat(displayName).isEqualTo("All Products")
            assertThat(resultCountText).isEqualTo("9")
        }
    }

    @Test
    fun `keeps the brand-wide categories on mobile on a tab with its own categories`() {
        stubAllProductsWithCategories()
        stubCategoriesScopedToPreorderTab(scopedTabKey = PREORDER_TAB_KEY)

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.MOBILE,
            selectedCategoryKey = PREORDER_TAB_KEY,
        )

        assertThat(response.categoryNodeKeys()).containsExactly("category:women|apparel_2", "category:home_living|bath")
    }

    @Test
    fun `selects the tab on mobile when one of its own categories is picked`() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
                BrandPageCategoryNavigationNode(filterKey = PREORDER_TAB_KEY, displayName = "Preorder", productCount = 4L),
            ),
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:women|apparel_2", displayName = "Apparel", productCount = 7L),
            ),
        )

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.MOBILE,
            selectedCategoryKey = "$PREORDER_TAB_KEY|women|apparel_2",
        )

        assertThat(response.selectedNodeKeys()).containsExactly(PREORDER_TAB_KEY)
    }

    @Test
    fun `omits All Products from the category section on mobile`() {
        stubAllProductsWithCategories()

        val response = retailerUser.getBrandPageCategoryNavigation(
            brandToken = brand.token,
            clientSize = ClientSize.MOBILE,
        )

        assertThat(response.categoryNodeKeys())
            .containsExactly("category:women|apparel_2", "category:home_living|bath")
    }

    @Test
    fun `returns 404 for an unknown brand token`() {
        val unknownToken = Token.generate<BRAND>()

        assertThatThrownBy {
            retailerUser.getBrandPageCategoryNavigation(
                brandToken = unknownToken,
                clientSize = ClientSize.DESKTOP,
            )
        }.isNotFound()
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = ClientSize::class, names = ["CLIENT_SIZE_UNKNOWN"])
    fun `returns 400 when clientSize is missing or unknown`(clientSize: ClientSize?) {
        assertThatThrownBy {
            retailerUser.getBrandPageCategoryNavigation(
                brandToken = brand.token,
                clientSize = clientSize,
            )
        }.isBadRequest("clientSize is required")
    }

    private fun assignAllRetailersToHideRailXp(isTreatment: Boolean) {
        settingsMutator.writeConfiguration(BRAND_PAGE_HIDE_CATEGORY_FILTERS_AFTER_SEARCH_XP_261203) {
            experiment {
                traffic = ONE_HUNDRED_PERCENT
                control("control") {
                    ratio = if (isTreatment) ZERO_PERCENT else ONE_HUNDRED_PERCENT
                    value = false
                }
                treatment("treatment") {
                    ratio = if (isTreatment) ONE_HUNDRED_PERCENT else ZERO_PERCENT
                    value = true
                }
            }
        }
        settingAssignmentRecorder.reset()
    }

    private fun stubNewArrivalsNavigation(weeklyCount: Long) {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(
                    filterKey = "category:All Products",
                    displayName = "All Products",
                    productCount = 50L,
                ),
                BrandPageCategoryNavigationNode(
                    filterKey = NEW_ARRIVALS_KEY,
                    displayName = "New",
                    productCount = 20L,
                    resultsSubsetCount = ResultsSubsetCount(
                        subsetKey = ResultsSubsetKeys.DAYS_SINCE_FIRST_PURCHASABLE_UNDER_7,
                        count = weeklyCount,
                    ),
                ),
                BrandPageCategoryNavigationNode(
                    filterKey = "category:bestsellers",
                    displayName = "Bestsellers",
                    productCount = 3L,
                ),
            ),
        )
    }

    private fun getNewArrivalsNavigation(xp: Boolean): GetBrandCategoryNavigationResponse {
        settingsMutator.writeSingleValue(BRAND_PAGE_NEW_TAB_DATE_SECTIONS_ENABLED_261104, true)
        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, true)
        settingsMutator.writeSingleValue(BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104, xp)
        return retailerUser.getBrandPageCategoryNavigation(brandToken = brand.token, clientSize = ClientSize.MOBILE)
    }

    private fun GetBrandCategoryNavigationResponse.newArrivalsNode(): BrandPageNavigationNode {
        return sections.single().nodes.single { it.key == NEW_ARRIVALS_KEY }
    }

    private fun seedDeliveredOrdersFromBrand(productCount: Int) {
        repeat(productCount) {
            val product = testSetupHelper.createProductForBrand(brand.token)
            val option = testSetupHelper.createProductOption(productToken = product.token, brandToken = brand.token)
            testSetupHelper.createOrderItemEvent(
                retailerToken = retailerUser.token,
                productToken = product.token,
                productOptionToken = option.token,
                brandToken = brand.token,
                state = OrderItem.State.DELIVERED,
            )
        }
    }

    private fun stubAllProductsWithSeasonsAndCategories() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
            ),
            preorderCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:preorder:fall_2025", displayName = "Fall 2025", productCount = 6L),
            ),
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:women|apparel_2", displayName = "Apparel", productCount = 7L),
            ),
        )
    }

    private fun stubAllProductsWithCategories() {
        stubNavigationData(
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
                BrandPageCategoryNavigationNode(filterKey = "category:bestsellers", displayName = "Bestsellers", productCount = 3L),
            ),
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:women|apparel_2", displayName = "Apparel", productCount = 7L),
                BrandPageCategoryNavigationNode(filterKey = "category:home_living|bath", displayName = "Bath", productCount = 2L),
            ),
        )
    }

    private fun stubCategoriesScopedToPreorderTab(scopedTabKey: String) {
        stubNavigationData(
            categoryKey = PREORDER_TAB_KEY,
            specialCategories = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:All Products", displayName = "All Products", productCount = 9L),
                BrandPageCategoryNavigationNode(filterKey = "category:bestsellers", displayName = "Bestsellers", productCount = 3L),
                BrandPageCategoryNavigationNode(filterKey = PREORDER_TAB_KEY, displayName = "Preorder", productCount = 4L),
            ),
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(filterKey = "$PREORDER_TAB_KEY|women|apparel_2", displayName = "Apparel", productCount = 4L),
            ),
            scopedTabKey = scopedTabKey,
        )
    }

    private fun GetBrandCategoryNavigationResponse.categorySection(): NavigationSection {
        return sections.single { it.sectionType == SectionType.AVAILABLE_TO_SHIP }
    }

    private fun GetBrandCategoryNavigationResponse.categoryNodeKeys(): List<String> {
        return categorySection().nodes.mapNotNull { it.key }
    }

    // Keys of every node marked isSelected across all sections (recursively).
    private fun GetBrandCategoryNavigationResponse.selectedNodeKeys(): List<String> {
        fun flatten(node: BrandPageNavigationNode): List<BrandPageNavigationNode> =
            listOf(node) + node.children.flatMap(::flatten)
        return sections.asSequence().flatMap { it.nodes }.flatMap(::flatten).filter { it.isSelected == true }
            .mapNotNull { it.key }.toList()
    }

    private fun seedPublishedCollectionWithProduct(
        productLifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
    ) {
        val product = testSetupHelper.createProductForBrand(brand.token, lifecycleState = productLifecycleState)
        testSetupHelper.createProductBasedCollection(
            brandToken = brand.token,
            state = ProductBasedCollectionState.PUBLISHED,
            items = listOf(
                ProductBasedCollectionEvent.ItemV2(
                    token = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id,
                    productToken = product.token.id,
                    ordering = 0,
                ),
            ),
        )
    }

    private fun seedPublishedCollectionWithImage(
        imageToken: Token<IMAGE>,
        isGeoRestrictedForRetailer: Boolean = false,
    ): ProductBasedCollectionEvent {
        val product = testSetupHelper.createProductForBrand(brand.token)
        if (isGeoRestrictedForRetailer) {
            serviceEventFixture.createProductGeoRestriction(
                productToken = product.token,
                brandToken = brand.token,
                country = Country.USA,
            )
        }
        return testSetupHelper.createProductBasedCollection(
            brandToken = brand.token,
            state = ProductBasedCollectionState.PUBLISHED,
            items = listOf(
                ProductBasedCollectionEvent.ItemV2(
                    token = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id,
                    productToken = product.token.id,
                    ordering = 0,
                ),
            ),
            image = Image(
                token = imageToken.id,
                type = Image.Type.PRODUCT,
                url = "https://cdn.faire.com/${imageToken.id}",
                width = 100L,
                height = 100L,
            ),
        )
    }

    @Test
    fun `attaches dataset images to category nodes, falling back to the brand default`() {
        // DbLayoutImages the dataset references (created via products so the tokens resolve to wire images).
        val apparelImageToken = Token.generate<IMAGE>()
        val brandDefaultImageToken = Token.generate<IMAGE>()
        seedProductImage(apparelImageToken)
        seedProductImage(brandDefaultImageToken)

        stubNavigationData(
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(filterKey = "category:women|apparel_2", displayName = "Apparel", productCount = 7L),
                BrandPageCategoryNavigationNode(filterKey = "category:home_living|bath", displayName = "Bath", productCount = 2L),
            ),
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = brandCatnavNodeImageProvider,
            keyToValue = mapOf(
                BrandCatnavNodeImageDynamoBackedDataProvider.Key(brand.token, "women|apparel_2") to listOf(apparelImageToken),
                BrandCatnavNodeImageDynamoBackedDataProvider.Key(brand.token, "__brand_default__") to listOf(brandDefaultImageToken),
            ),
        )

        val availableToShip = retailerUser.getBrandPageCategoryNavigation(brandToken = brand.token, clientSize = ClientSize.MOBILE)
            .categorySection()

        // Apparel has its own dataset image; Bath has no row, so it falls back to the brand-default image.
        assertThat(availableToShip.nodes.single { it.key == "category:women|apparel_2" }.image?.token).isEqualTo(apparelImageToken.id)
        assertThat(availableToShip.nodes.single { it.key == "category:home_living|bath" }.image?.token).isEqualTo(brandDefaultImageToken.id)
    }

    @Test
    fun `attaches dataset images to nested C3 and C4 category nodes`() {
        val c3ImageToken = Token.generate<IMAGE>()
        val c4ImageToken = Token.generate<IMAGE>()
        val brandDefaultImageToken = Token.generate<IMAGE>()
        seedProductImage(c3ImageToken)
        seedProductImage(c4ImageToken)
        seedProductImage(brandDefaultImageToken)

        stubNavigationData(
            categoryNodes = listOf(
                BrandPageCategoryNavigationNode(
                    filterKey = "category:women|apparel_2",
                    displayName = "Apparel",
                    productCount = 7L,
                    children = listOf(
                        BrandPageCategoryNavigationNode(
                            filterKey = "category:women|apparel_2|jeans",
                            displayName = "Jeans",
                            productCount = 4L,
                            children = listOf(
                                BrandPageCategoryNavigationNode(
                                    filterKey = "category:women|apparel_2|jeans|taxonomy_type:Skinny",
                                    displayName = "Skinny",
                                    productCount = 1L,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = brandCatnavNodeImageProvider,
            keyToValue = mapOf(
                BrandCatnavNodeImageDynamoBackedDataProvider.Key(brand.token, "women|apparel_2|jeans") to listOf(c3ImageToken),
                BrandCatnavNodeImageDynamoBackedDataProvider.Key(brand.token, "women|apparel_2|jeans|taxonomy_type:Skinny") to listOf(c4ImageToken),
                BrandCatnavNodeImageDynamoBackedDataProvider.Key(brand.token, "__brand_default__") to listOf(brandDefaultImageToken),
            ),
        )

        val c2 = retailerUser.getBrandPageCategoryNavigation(brandToken = brand.token, clientSize = ClientSize.MOBILE)
            .categorySection()
            .nodes.single { it.key == "category:women|apparel_2" }
        val c3 = c2.children.single()
        val c4 = c3.children.single()

        // C2 has no dataset row and falls back to the brand default; C3 and C4 resolve their own images.
        assertThat(c2.image?.token).isEqualTo(brandDefaultImageToken.id)
        assertThat(c3.image?.token).isEqualTo(c3ImageToken.id)
        assertThat(c4.image?.token).isEqualTo(c4ImageToken.id)
    }

    private fun seedProductImage(imageToken: Token<IMAGE>) {
        testSetupHelper.createProductForBrand(
            brand.token,
            images = listOf(
                Image(token = imageToken.id, type = Image.Type.PRODUCT, url = "https://cdn.faire.com/${imageToken.id}", width = 100L, height = 100L),
            ),
        )
    }

    private fun stubNavigationData(
        categoryKey: String? = null,
        specialCategories: List<BrandPageCategoryNavigationNode> = listOf(),
        preorderCategories: List<BrandPageCategoryNavigationNode> = listOf(),
        categoryNodes: List<BrandPageCategoryNavigationNode> = listOf(),
        scopedTabKey: String? = null,
    ) {
        searchServiceClient.setBrandPageCategoryNavigationDataResponse(
            GetBrandPageCategoryNavigationDataRequest(brandToken = brand.token.id, categoryKey = categoryKey),
            GetBrandPageCategoryNavigationDataResponse(
                specialCategories = specialCategories,
                preorderCategories = preorderCategories,
                categoryNodes = categoryNodes,
                scopedTabKey = scopedTabKey,
            ),
        )
    }
}
