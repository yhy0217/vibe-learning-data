package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.api.isUnauthorized
import com.faire.category.CategoryPathIdentifiers
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.Clock
import com.faire.events.ImpressionTester
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_SHOP_PAGE_SIZE
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.CONTROL_PAGE_SIZE
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.EXPANDED_PAGE_SIZE
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.GetFaireSourceShopPageFilteredComponentsRequest
import com.faire.proto.data.GetFaireSourceShopPageFilteredComponentsResponse
import com.faire.proto.data.GetFaireSourceShopPageFiltersRequest
import com.faire.proto.data.GetFaireSourceShopPageFiltersResponse
import com.faire.proto.data.GetFaireSourceShopPageRefinementsRequest
import com.faire.proto.data.Membership
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RefinementPill
import com.faire.proto.data.RefinementSection
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SearchProductFilterSectionsRpcResponse
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.retailers.insider.MembershipEligibility
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SearchFilterKeys.FAIRE_SOURCE_FILTER_KEY
import com.faire.settings.FulfilledByFaireSetting.ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val ECO_FRIENDLY_FILTER_KEY = "maker_value:eco_friendly"
private val MAKER_VALUE_REFINEMENT_SECTION = RefinementSection(
    singleSelect = RefinementSection.SingleSelect(),
    fieldName = FilterSection.FieldName.MAKER_VALUE,
)
private val ECO_FRIENDLY_REFINEMENT_PILL = RefinementPill(
    toggle = RefinementPill.Toggle(
        key = ECO_FRIENDLY_FILTER_KEY,
        displayName = "Eco-friendly",
        state = RefinementPill.State.SELECTED,
    ),
    fieldName = FilterSection.FieldName.MAKER_VALUE,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetLayoutV3FaireSourceShopProductViewActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        membershipUtils.enrollInInsider(retailer.token, MembershipEligibility.NAM_V4_LOW)
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
        settingsMutator.writeSingleValue(FAIRE_SOURCE_SHOP_PAGE_SIZE, CONTROL_PAGE_SIZE.toLong())
    }

    @Test
    fun `can get faire source shop view layout`() {
        val viewLayout = retailer.getFaireSourceShopProductViewLayout().viewLayout!!
        val viewLayoutRequestId = viewLayout.loggingData!!.requestId

        with(viewLayout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(
                DisplayPageType.FAIRE_SOURCE_SHOP_PAGE,
            )
            assertThat(containerIdentifier).isEqualTo("FAIRE_SOURCE_SHOP_PAGE")
            assertThat(requestId).isNotNull()
        }

        val section = viewLayout.content.single()
        with(section) {
            assertThat(isRequiredForInteractivity).isTrue()
            assertThat(loggingData?.sectionPosition).isEqualTo(1)
            assertThat(style?.responsiveHorizontalPadding).isEqualTo(
                ResponsiveSpacing(
                    mobileAndAbove = Spacing.R,
                    tabletAndAbove = Spacing.R,
                    desktopAndAbove = Spacing.R,
                ),
            )
            assertThat(filterablePaginatedSection?.interPageSpacing).isEqualTo(
                ResponsiveSpacing(mobileAndAbove = Spacing.XS),
            )
        }

        with(section.filterablePaginatedSection!!.filterBarConfiguration!!.loggingData!!) {
            assertThat(requestId).isEqualTo(viewLayoutRequestId)
            assertThat(componentContainerDefinition).isNull()
        }
    }

    @Test
    fun `can get faire source shop view layout with grid immersion setting enabled`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)

        val viewLayout = retailer.getFaireSourceShopProductViewLayout().viewLayout!!
        val viewLayoutRequestId = viewLayout.loggingData!!.requestId

        with(viewLayout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(
                DisplayPageType.FAIRE_SOURCE_SHOP_PAGE,
            )
            assertThat(containerIdentifier).isEqualTo("FAIRE_SOURCE_SHOP_PAGE")
            assertThat(requestId).isNotNull()
        }

        val section = viewLayout.content.single()
        with(section) {
            assertThat(isRequiredForInteractivity).isTrue()
            assertThat(loggingData?.sectionPosition).isEqualTo(1)
            assertThat(style?.responsiveHorizontalPadding).isEqualTo(
                ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
            )
            assertThat(filterablePaginatedSection?.interPageSpacing).isEqualTo(
                ResponsiveSpacing(mobileAndAbove = Spacing.XS),
            )
        }

        with(section.filterablePaginatedSection!!.filterBarConfiguration!!.loggingData!!) {
            assertThat(requestId).isEqualTo(viewLayoutRequestId)
            assertThat(componentContainerDefinition).isNull()
        }
    }

    @Test
    fun `view layout echoes display page type if provided`() {
        val customDisplayPageType = DisplayPageType.FAIRE_SOURCE_SHOP_SEARCH_RESULTS_PAGE

        val viewLayout = retailer.getFaireSourceShopProductViewLayout(
            displayPageType = customDisplayPageType,
        ).viewLayout!!

        with(viewLayout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(customDisplayPageType)
            assertThat(containerIdentifier).isEqualTo(customDisplayPageType.name)
            assertThat(requestId).isNotNull()
        }
    }

    @Test
    fun `web faire source shop view layout does not set filter bar mode`() {
        val viewLayout = retailer.getFaireSourceShopProductViewLayout().viewLayout!!

        val filterBarMode = viewLayout.content.single()
            .filterablePaginatedSection!!.filterBarConfiguration!!.filterBarMode
        assertThat(filterBarMode).isNull()
    }

    @Test
    fun `mobile faire source shop view layout does not set filter bar mode`() {
        val viewLayout = actionScopedRequestInformationProvider.asMobileClient {
            retailer.getFaireSourceShopProductViewLayout().viewLayout!!
        }

        val filterBarMode = viewLayout.content.single()
            .filterablePaginatedSection!!.filterBarConfiguration!!.filterBarMode
        assertThat(filterBarMode).isNull()
    }

    @Test
    fun `returns empty response for filtered components when retailer token is null`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        val request = GetFaireSourceShopPageFilteredComponentsRequest()
        val response = anonymousUserTester.getFaireSourceShopProductFilteredComponents(request)

        assertThat(response).isEqualTo(GetFaireSourceShopPageFilteredComponentsResponse())
    }

    @Test
    fun `filtered components throws bad request for invalid filter keys`() {
        val invalidFilterKey = "invalid:malformed_filter_key"
        val request = GetFaireSourceShopPageFilteredComponentsRequest(filterKeys = listOf(invalidFilterKey))

        assertThatThrownBy {
            retailer.getFaireSourceShopProductFilteredComponents(request)
        }.isBadRequest()
    }

    @Test
    fun `can return valid empty filtered components without searched products`() {
        val categoryFilterKey = "category:women|apparel_2|outerwear"

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(categoryFilterKey),
            results = listOf(),
        )

        val request = GetFaireSourceShopPageFilteredComponentsRequest(filterKeys = listOf(categoryFilterKey))
        val response = retailer.getFaireSourceShopProductFilteredComponents(request)

        assertValidFilteredComponentsResponse(
            response,
            expectedTotalResults = 0L,
            expectedPageNumber = 1L,
            expectedPageSize = CONTROL_PAGE_SIZE.toLong(),
        )
        assertThat(response.layoutComponents!!.components).hasSize(1)

        // Verify the NoResultsHeaderComponent is present with filter-specific messaging
        val component = response.layoutComponents!!.components.single()
        with(component) {
            assertThat(headerComponent).isNotNull()
            assertThat(headerComponent!!.title!!.text).isEqualTo("No results match these filters")
            assertThat(headerComponent!!.subTitle!!.text).isEqualTo("Adjust or clear your filters to see more results.")
            assertThat(loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
        }

        // Verify the component got a layout slot using the template
        val layoutConfigs = response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs
        assertThat(layoutConfigs).isNotNull()
        assertThat(layoutConfigs!!.mobileAndAbove).isNotEmpty()
    }

    @Test
    fun `can get faire source shop filtered components`() {
        val faireSourceProducts = createAndOverrideFaireSourceProducts(2)

        val request = GetFaireSourceShopPageFilteredComponentsRequest()
        val response = retailer.getFaireSourceShopProductFilteredComponents(request)

        assertValidFilteredComponentsResponse(
            response,
            expectedTotalResults = 2L,
            expectedPageNumber = 1L,
            expectedPageSize = CONTROL_PAGE_SIZE.toLong(),
        )

        val components = response.layoutComponents!!.components
        assertThat(components).hasSize(2)
        assertComponentsContainProducts(components, faireSourceProducts)

        // The default logging data is for FAIRE_SOURCE_SHOP_PAGE_PRODUCTS if the client doesn't pass a container definition.
        for (component in components) {
            val loggingData = component.loggingData!!
            assertThat(loggingData.componentContainerDefinition).isNotNull()
            assertThat(loggingData.componentContainerDefinition!!.productContainerDefinition?.productSurfaceContainer)
                .isEqualTo(ProductSurfaceContainer.FAIRE_SOURCE_SHOP_PAGE_PRODUCTS)
            assertThat(loggingData.componentName).isEqualTo(ProductSurfaceContainer.FAIRE_SOURCE_SHOP_PAGE_PRODUCTS.name)
        }
    }

    @Test
    fun `category browse uses faire source hub catnav rpc`() {
        createAndOverrideFaireSourceProducts(count = 1)

        retailer.getFaireSourceShopProductFilteredComponents(GetFaireSourceShopPageFilteredComponentsRequest())

        assertThat(searchServiceClient.getPreviousSearchFaireSourceHubCatNavRequest()!!.returnSettingsToAssignOnGridView)
            .isTrue()
        assertThat(searchServiceClient.getPreviousSearchFaireSourceHubCatNavRequest()!!.productContainerDefinition)
            .isEqualTo(
                ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_SHOP_PAGE_PRODUCTS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        assertThat(searchServiceClient.getPreviousSearchProductsCatNavRequest()).isNull()
    }

    @Test
    fun `filtered components do not have findSimilarProductsMetadata`() {
        createAndOverrideFaireSourceProducts(3)

        val request = GetFaireSourceShopPageFilteredComponentsRequest()
        val response = retailer.getFaireSourceShopProductFilteredComponents(request)

        assertValidFilteredComponentsResponse(
            response,
            expectedTotalResults = 3L,
            expectedPageNumber = 1L,
            expectedPageSize = CONTROL_PAGE_SIZE.toLong(),
        )

        val components = response.layoutComponents!!.components
        assertThat(components).hasSize(3)

        // Verify findSimilarProductsMetadata is null on all product tiles
        val productTiles = components.mapNotNull { component ->
            component.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product
        }
        assertThat(productTiles).hasSize(3)
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.findSimilarProductsMetadata).isNull()
        }
    }

    @Test
    fun `filtered components hide the shared minimum when the shared minimum experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112, true)
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(75_00L, CurrencyUnit.USD))
        testSetupHelper.updateRetailer(retailer.token) { event ->
            event.copy(latestMembership = Membership(state = Membership.State.ACTIVE))
        }
        val products = List(2) { index ->
            val brandToken = testSetupHelper.createBrand(
                fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
            ).token
            testSetupHelper.addInsiderBenefitsForRetailer(
                retailerToken = retailer.token,
                brandToken = brandToken,
                freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_STATE,
            )
            testSetupHelper.createProductForBrand(
                brandToken = brandToken,
                taxonomyType = "Test Product Type",
                name = "Faire source product $index",
                categories = listOf("home", "home|decor"),
            ).token
        }
        overrideFaireSourceProducts(products)

        val response = retailer.getFaireSourceShopProductFilteredComponents(GetFaireSourceShopPageFilteredComponentsRequest())

        val brands = response.layoutComponents!!.components.mapNotNull { component ->
            component.tileWrapperComponent?.tile?.productWithBrandInfoTile?.brand
        }
        assertThat(brands).hasSize(2)
        assertThat(brands.map { it.minimumOrderAmount }).containsOnly(null)
    }

    @Test
    fun `can get faire source shop filtered components paginated`() {
        val faireSourceProducts = createAndOverrideFaireSourceProducts(5)

        // Request 3/5 products on the first page
        val firstPageRequest = GetFaireSourceShopPageFilteredComponentsRequest(
            paginationData = RequestPaginationData(
                pageNumber = 1L,
                pageSize = 3L,
            ),
        )
        val firstPageResponse = retailer.getFaireSourceShopProductFilteredComponents(firstPageRequest)

        // Request remaining 2/5 products on the second page
        val secondPageRequest = GetFaireSourceShopPageFilteredComponentsRequest(
            paginationData = RequestPaginationData(
                pageNumber = 2L,
                pageSize = 3L,
            ),
        )
        val secondPageResponse = retailer.getFaireSourceShopProductFilteredComponents(secondPageRequest)

        assertValidFilteredComponentsResponse(firstPageResponse, expectedTotalResults = 5L, expectedPageNumber = 1L, expectedPageSize = 3L)
        assertValidFilteredComponentsResponse(secondPageResponse, expectedTotalResults = 5L, expectedPageNumber = 2L, expectedPageSize = 3L)

        val firstPageComponents = firstPageResponse.layoutComponents!!.components
        assertThat(firstPageComponents).hasSize(3)
        val secondPageComponents = secondPageResponse.layoutComponents!!.components
        assertThat(secondPageComponents).hasSize(2)

        val firstPageTokens = firstPageComponents.mapNotNull { component ->
            component.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token
        }
        val secondPageTokens = secondPageComponents.mapNotNull { component ->
            component.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token
        }

        val allComponents = firstPageComponents + secondPageComponents
        assertComponentsContainProducts(allComponents, faireSourceProducts)

        // No overlap between pages
        assertThat(firstPageTokens.intersect(secondPageTokens.toSet())).isEmpty()
    }

    @Test
    fun `filtered components honor explicit page size 45 with five column expanded template`() {
        val faireSourceProducts = createAndOverrideFaireSourceProducts(EXPANDED_PAGE_SIZE)
        TestErrorAppender.removeMessagesContaining("Component unused in SDUI Layout")

        val response = retailer.getFaireSourceShopProductFilteredComponents(
            GetFaireSourceShopPageFilteredComponentsRequest(
                paginationData = RequestPaginationData(
                    pageNumber = 1L,
                    pageSize = EXPANDED_PAGE_SIZE.toLong(),
                ),
            ),
        )

        assertValidFilteredComponentsResponse(
            response,
            expectedTotalResults = EXPANDED_PAGE_SIZE.toLong(),
            expectedPageNumber = 1L,
            expectedPageSize = EXPANDED_PAGE_SIZE.toLong(),
        )
        assertThat(response.layoutComponents!!.components).hasSize(EXPANDED_PAGE_SIZE)
        assertComponentsContainProducts(response.layoutComponents!!.components, faireSourceProducts)

        val layoutConfigs = response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        assertThat(layoutConfigs.desktopAndAbove.first().componentWidth).isEqualTo(20.0f)
        assertThat(layoutConfigs.xLargeAndAbove.first().componentWidth).isEqualTo(20.0f)
        assertThat(TestErrorAppender.takeEntries()).isEmpty()
    }

    @Test
    fun `can get faire source shop filtered components with custom product container definition`() {
        val faireSourceProducts = createAndOverrideFaireSourceProducts(3)

        val customContainerDefinition = ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_SHOP_SEARCH_RESULTS_PRODUCTS,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        )

        val request = GetFaireSourceShopPageFilteredComponentsRequest(
            productContainerDefinition = customContainerDefinition,
        )
        val response = retailer.getFaireSourceShopProductFilteredComponents(request)

        assertValidFilteredComponentsResponse(
            response,
            expectedTotalResults = 3L,
            expectedPageNumber = 1L,
            expectedPageSize = CONTROL_PAGE_SIZE.toLong(),
        )

        val components = response.layoutComponents!!.components
        assertThat(components).hasSize(3)
        assertComponentsContainProducts(components, faireSourceProducts)

        // Verify that the custom container definition is used in the component logging data
        for (component in components) {
            val loggingData = component.loggingData!!
            assertThat(loggingData.componentContainerDefinition).isNotNull()
            assertThat(loggingData.componentContainerDefinition!!.productContainerDefinition).isEqualTo(customContainerDefinition)
            assertThat(loggingData.componentName).isEqualTo(customContainerDefinition.productSurfaceContainer?.name)
        }
    }

    @Test
    fun `can get faire source shop filtered components with filters`() {
        val womensApparelProducts = (1..3).map { index ->
            testSetupHelper.createProductForBrand(
                brandToken = testSetupHelper.createBrand().token,
                taxonomyType = "Bomber Jacket - Women's",
                name = "Bomber Jacket $index",
                categories = listOf("home", "home|decor"),
            ).token
        }
        val homeDecorProducts = (1..3).map { index ->
            testSetupHelper.createProductForBrand(
                brandToken = testSetupHelper.createBrand().token,
                taxonomyType = "Home Decor",
                name = "Home decor product $index",
                categories = listOf("home", "home|decor"),
            ).token
        }

        val homeDecorCategory = "category:home|decor"

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(),
            results = homeDecorProducts + womensApparelProducts,
        )

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(homeDecorCategory),
            results = homeDecorProducts,
        )

        val filteredRequest = GetFaireSourceShopPageFilteredComponentsRequest(
            filterKeys = listOf(homeDecorCategory),
        )
        val filteredResponse = retailer.getFaireSourceShopProductFilteredComponents(filteredRequest)

        assertValidFilteredComponentsResponse(
            filteredResponse,
            expectedTotalResults = 3L,
            expectedPageNumber = 1L,
            expectedPageSize = CONTROL_PAGE_SIZE.toLong(),
        )

        val components = filteredResponse.layoutComponents!!.components
        assertThat(components).hasSize(3)
        assertComponentsContainProducts(components, homeDecorProducts)
    }

    @Test
    fun `returns empty response for filters when retailer token is null`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        val request = GetFaireSourceShopPageFiltersRequest()
        val response = anonymousUserTester.getFaireSourceShopProductFilters(request)

        assertThat(response).isEqualTo(GetFaireSourceShopPageFiltersResponse())
    }

    @Test
    fun `filters throws bad request for invalid filter keys`() {
        val invalidFilterKey = "invalid:malformed_filter_key"
        val request = GetFaireSourceShopPageFiltersRequest(filterKeys = listOf(invalidFilterKey))

        assertThatThrownBy {
            retailer.getFaireSourceShopProductFilters(request)
        }.isBadRequest()
    }

    @Test
    fun `empty filter sections when no product filters are available`() {
        val request = GetFaireSourceShopPageFiltersRequest()
        val response = retailer.getFaireSourceShopProductFilters(request)

        assertThat(response.filterSections).isEmpty()
        assertThat(response.totalResultsCount).isEqualTo(0)
        assertThat(response.formattedTotalResultsCount).isEqualTo("0")
    }

    @Test
    fun `get filters without providing request filters`() {
        searchServiceClient.overrideFilterSectionsForCategory(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(),
            filterSections = listOf(
                FilterSection(
                    options = listOf(
                        FilterOption(
                            key = "maker_value:eco_friendly",
                            resultsCount = 2L,
                        ),
                        FilterOption(
                            key = "maker_value:hand_made",
                            resultsCount = 1L,
                        ),
                    ),
                    fieldName = FilterSection.FieldName.MAKER_VALUE,
                ),
            ),
        )

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(),
            results = List(3) { Token.generate() },
        )

        val request = GetFaireSourceShopPageFiltersRequest()
        val response = retailer.getFaireSourceShopProductFilters(request)

        assertThat(response.filterSections).hasSize(1)
        assertThat(response.filterSections.first().fieldName).isEqualTo(FilterSection.FieldName.MAKER_VALUE)

        val optionKeys = response.filterSections.first().options.map { it.key }
        assertThat(optionKeys).containsExactlyInAnyOrder("maker_value:eco_friendly", "maker_value:hand_made")

        assertThat(response.totalResultsCount).isEqualTo(3L)
        assertThat(response.formattedTotalResultsCount).isEqualTo("3")
    }

    @Test
    fun `get filters while providing request category filters`() {
        val categoryFilterKey = "category:women|apparel_2|outerwear"

        searchServiceClient.overrideFilterSectionsForCategory(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(categoryFilterKey),
            filterSections = listOf(
                FilterSection(
                    options = listOf(
                        FilterOption(
                            key = "maker_value:eco_friendly",
                            resultsCount = 4L,
                        ),
                        FilterOption(
                            key = "maker_value:hand_made",
                            resultsCount = 2L,
                        ),
                    ),
                    fieldName = FilterSection.FieldName.MAKER_VALUE,
                ),
            ),
        )

        val womenOuterwearProducts = (1..6).map { index ->
            testSetupHelper.createProductForBrand(
                brandToken = testSetupHelper.createBrand().token,
                taxonomyType = "Bomber Jacket - Women's",
                name = "Women outerwear product $index",
                categories = listOf("women", "women|apparel_2", "women|apparel_2|outerwear"),
            ).token
        }

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(categoryFilterKey),
            results = womenOuterwearProducts,
        )

        val request = GetFaireSourceShopPageFiltersRequest(filterKeys = listOf(categoryFilterKey))
        val response = retailer.getFaireSourceShopProductFilters(request)

        assertThat(response.filterSections).hasSize(1)
        assertThat(response.filterSections.first().fieldName).isEqualTo(FilterSection.FieldName.MAKER_VALUE)

        val optionKeys = response.filterSections.first().options.map { it.key }
        assertThat(optionKeys).containsExactlyInAnyOrder("maker_value:eco_friendly", "maker_value:hand_made")

        assertThat(response.totalResultsCount).isEqualTo(6L)
        assertThat(response.formattedTotalResultsCount).isEqualTo("6")
    }

    @Test
    fun `get filters with query uses search endpoint`() {
        val query = "handmade candles"

        val filterSections = listOf(
            FilterSection(
                options = listOf(
                    FilterOption(
                        key = "category:home|decor",
                        resultsCount = 10L,
                    ),
                    FilterOption(
                        key = "category:home|decor|candles",
                        resultsCount = 8L,
                    ),
                ),
                fieldName = FilterSection.FieldName.CATEGORY,
            ),
        )
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = query,
            filterKeys = listOf(FAIRE_SOURCE_FILTER_KEY),
            response = SearchProductFilterSectionsRpcResponse(
                totalProductsCount = 10L,
                formattedTotalProductsCount = "10",
                refinementContainer = RefinementContainer(
                    refinementPills = listOf(),
                    filterSections = filterSections,
                ),
            ),
        )

        val request = GetFaireSourceShopPageFiltersRequest(query = query)
        val response = retailer.getFaireSourceShopProductFilters(request)

        assertThat(response.filterSections).hasSize(1)
        assertThat(response.filterSections.first().fieldName).isEqualTo(FilterSection.FieldName.CATEGORY)
        assertThat(response.totalResultsCount).isEqualTo(10L)
        assertThat(response.formattedTotalResultsCount).isEqualTo("10")
    }

    @Test
    fun `get filters with query and filter keys merges both`() {
        val query = "handmade candles"
        val categoryFilterKey = "category:home|decor"

        val filterSections = listOf(
            FilterSection(
                options = listOf(
                    FilterOption(
                        key = "maker_value:eco_friendly",
                        resultsCount = 5L,
                    ),
                ),
                fieldName = FilterSection.FieldName.MAKER_VALUE,
            ),
        )
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = query,
            filterKeys = listOf(categoryFilterKey, FAIRE_SOURCE_FILTER_KEY),
            response = SearchProductFilterSectionsRpcResponse(
                totalProductsCount = 5L,
                formattedTotalProductsCount = "5",
                refinementContainer = RefinementContainer(
                    refinementPills = listOf(),
                    filterSections = filterSections,
                ),
            ),
        )

        val request = GetFaireSourceShopPageFiltersRequest(
            query = query,
            filterKeys = listOf(categoryFilterKey),
        )
        val response = retailer.getFaireSourceShopProductFilters(request)

        assertThat(response.filterSections).hasSize(1)
        assertThat(response.filterSections.first().fieldName).isEqualTo(FilterSection.FieldName.MAKER_VALUE)
        assertThat(response.totalResultsCount).isEqualTo(5L)
        assertThat(response.formattedTotalResultsCount).isEqualTo("5")
    }

    @Test
    fun `get filters with empty query falls back to category navigation`() {
        searchServiceClient.overrideFilterSectionsForCategory(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(),
            filterSections = listOf(
                FilterSection(
                    options = listOf(
                        FilterOption(
                            key = "maker_value:eco_friendly",
                            resultsCount = 2L,
                        ),
                    ),
                    fieldName = FilterSection.FieldName.MAKER_VALUE,
                ),
            ),
        )

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(),
            results = List(2) { Token.generate() },
        )

        val request = GetFaireSourceShopPageFiltersRequest(query = "")
        val response = retailer.getFaireSourceShopProductFilters(request)

        assertThat(response.filterSections).hasSize(1)
        assertThat(response.filterSections.first().fieldName).isEqualTo(FilterSection.FieldName.MAKER_VALUE)
        assertThat(response.totalResultsCount).isEqualTo(2L)
        assertThat(response.formattedTotalResultsCount).isEqualTo("2")
    }

    @Test
    fun `get filters with blank query falls back to category navigation`() {
        searchServiceClient.overrideFilterSectionsForCategory(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(),
            filterSections = listOf(
                FilterSection(
                    options = listOf(
                        FilterOption(
                            key = "maker_value:hand_made",
                            resultsCount = 3L,
                        ),
                    ),
                    fieldName = FilterSection.FieldName.MAKER_VALUE,
                ),
            ),
        )

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(),
            results = List(3) { Token.generate() },
        )

        val request = GetFaireSourceShopPageFiltersRequest(query = "   ")
        val response = retailer.getFaireSourceShopProductFilters(request)

        assertThat(response.filterSections).hasSize(1)
        assertThat(response.filterSections.first().fieldName).isEqualTo(FilterSection.FieldName.MAKER_VALUE)
        assertThat(response.totalResultsCount).isEqualTo(3L)
        assertThat(response.formattedTotalResultsCount).isEqualTo("3")
    }

    @Test
    fun `get filters with query merges inferred filter keys from query processing`() {
        val query = "eco friendly home decor"
        val inferredFilterKey = "maker_value:eco_friendly"
        val explicitFilterKey = "category:home|decor"

        searchServiceClient.overrideProcessQueryTextInferredFilterKeys(
            query = query,
            inferredFilterKeys = listOf(inferredFilterKey),
        )

        val filterSections = listOf(
            FilterSection(
                options = listOf(
                    FilterOption(
                        key = "wholesale_price:0-50",
                        resultsCount = 15L,
                    ),
                ),
                fieldName = FilterSection.FieldName.WHOLESALE_PRICE,
            ),
        )
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = query,
            filterKeys = listOf(FAIRE_SOURCE_FILTER_KEY, inferredFilterKey, explicitFilterKey),
            response = SearchProductFilterSectionsRpcResponse(
                totalProductsCount = 15L,
                formattedTotalProductsCount = "15",
                refinementContainer = RefinementContainer(
                    refinementPills = listOf(),
                    filterSections = filterSections,
                ),
            ),
        )

        val request = GetFaireSourceShopPageFiltersRequest(
            query = query,
            filterKeys = listOf(explicitFilterKey),
        )
        val response = retailer.getFaireSourceShopProductFilters(request)

        assertThat(response.filterSections).hasSize(1)
        assertThat(response.filterSections.first().fieldName).isEqualTo(FilterSection.FieldName.WHOLESALE_PRICE)
        assertThat(response.totalResultsCount).isEqualTo(15L)
        assertThat(response.formattedTotalResultsCount).isEqualTo("15")
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `includes market banner in above filter bar components when market event is active`(isWeb: Boolean) {
        testSetupHelper.createPromotionalEvent(
            startAt = clock.currentDateTime().minusDays(5),
            endAt = clock.currentDateTime().plusDays(5),
        )

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(),
            results = listOf(),
        )

        val response = if (isWeb) {
            actionScopedRequestInformationProvider.asWebBrowser {
                retailer.getFaireSourceShopProductFilteredComponents(GetFaireSourceShopPageFilteredComponentsRequest())
            }
        } else {
            actionScopedRequestInformationProvider.asMobileClient {
                retailer.getFaireSourceShopProductFilteredComponents(GetFaireSourceShopPageFilteredComponentsRequest())
            }
        }

        // Web renders the title with HTML bold tags; mobile uses plain text
        val expectedTitle = if (isWeb) {
            "<b>Faire Market specials are here!</b> Promotions vary by brand."
        } else {
            "Faire Market specials are here! Promotions vary by brand."
        }

        assertThat(response.aboveFilterBarLayoutComponents).isNotNull()
        assertThat(response.aboveFilterBarLayoutComponents!!.components).hasSize(1)

        val marketBannerComponent = response.aboveFilterBarLayoutComponents!!.components.first()
        with(marketBannerComponent) {
            assertThat(headerComponent!!.title!!.text).isEqualTo(expectedTitle)
            assertThat(headerComponent!!.title!!.prefixElement!!.icon!!.type).isEqualTo(FaireIcon.Type.FAIRE_SUMMER_MARKET)
            assertThat(headerComponent!!.title!!.style!!.color!!.name).isEqualTo("CORE_TEXT_PRIMARY_INVERSE")
            assertThat(style!!.backgroundColor!!.name).isEqualTo("CORE_SURFACE_PRIMARY_MARKET")
            assertThat(loggingData).isNotNull()
        }
    }

    @Test
    fun `impression requests are recorded when products are returned for web`() {
        val faireSourceProducts = createAndOverrideFaireSourceProducts(3)

        val request = GetFaireSourceShopPageFilteredComponentsRequest()
        actionScopedRequestInformationProvider.asWebBrowser {
            retailer.getFaireSourceShopProductFilteredComponents(request)
        }

        assertImpressionLogging(faireSourceProducts)
    }

    @Test
    fun `impression requests are recorded when products are returned for mobile`() {
        val faireSourceProducts = createAndOverrideFaireSourceProducts(3)

        val request = GetFaireSourceShopPageFilteredComponentsRequest()
        actionScopedRequestInformationProvider.asMobileClient {
            retailer.getFaireSourceShopProductFilteredComponents(request)
        }

        assertImpressionLogging(faireSourceProducts)
    }

    @Test
    fun `impression requests are recorded even when no products are returned`() {
        // Set up search to return no products
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(),
            results = listOf(),
        )

        val request = GetFaireSourceShopPageFilteredComponentsRequest()
        retailer.getFaireSourceShopProductFilteredComponents(request)

        // Verify impression request was still recorded even though no products were returned
        val impressionRequests = impressionTester.getImpressionRequests()
        assertThat(impressionRequests).hasSize(1)

        with(impressionRequests.single()) {
            assertThat(requestId).isNotNull()
            assertThat(path).isEqualTo("/api/v3/layout/faire-source-shop/filtered-components")
            assertThat(retailerToken).isEqualTo(retailer.token.id)
        }

        // Verify no product impressions were recorded (since there were no products)
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).isEmpty()
    }

    @Test
    fun `filtered components hide faireSourceLabel`() {
        val faireSourceProducts = (1..2).map { index ->
            testSetupHelper.createProductForBrand(
                brandToken = testSetupHelper.createBrand(
                    fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
                ).token,
                taxonomyType = "Test Product Type",
                name = "Faire source product $index",
                categories = listOf("home", "home|decor"),
            ).token
        }
        overrideFaireSourceProducts(faireSourceProducts)

        val webBrands = actionScopedRequestInformationProvider.asWebBrowser {
            retailer.getFaireSourceShopProductFilteredComponents(GetFaireSourceShopPageFilteredComponentsRequest())
        }.layoutComponents!!.components.mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.brand }
        assertThat(webBrands).hasSize(2)
        assertThat(webBrands).allSatisfy { brand ->
            assertThat(brand.faireSourceLabel).isNull()
        }

        val mobileBrands = actionScopedRequestInformationProvider.asMobileClient {
            retailer.getFaireSourceShopProductFilteredComponents(GetFaireSourceShopPageFilteredComponentsRequest())
        }.layoutComponents!!.components.mapNotNull { it.tileWrapperComponent?.tile?.productTile?.brandInfo }
        assertThat(mobileBrands).hasSize(2)
        assertThat(mobileBrands).allSatisfy { brand ->
            assertThat(brand.faireSourceLabel).isNull()
        }
    }

    @Test
    fun `filtered components hide insiderLabel`() {
        val faireSourceProducts = (1..2).map { index ->
            val brandToken = testSetupHelper.createBrand(
                fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
            ).token
            testSetupHelper.addInsiderBenefitsForRetailer(
                retailerToken = retailer.token,
                brandToken = brandToken,
                freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
            )
            testSetupHelper.createProductForBrand(
                brandToken = brandToken,
                taxonomyType = "Test Product Type",
                name = "Faire source product $index",
                categories = listOf("home", "home|decor"),
            ).token
        }
        overrideFaireSourceProducts(faireSourceProducts)

        val webBrands = actionScopedRequestInformationProvider.asWebBrowser {
            retailer.getFaireSourceShopProductFilteredComponents(GetFaireSourceShopPageFilteredComponentsRequest())
        }.layoutComponents!!.components.mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.brand }
        assertThat(webBrands).hasSize(2)
        assertThat(webBrands).allSatisfy { brand ->
            assertThat(brand.insiderLabel).isNull()
        }

        val mobileBrands = actionScopedRequestInformationProvider.asMobileClient {
            retailer.getFaireSourceShopProductFilteredComponents(GetFaireSourceShopPageFilteredComponentsRequest())
        }.layoutComponents!!.components.mapNotNull { it.tileWrapperComponent?.tile?.productTile?.brandInfo }
        assertThat(mobileBrands).hasSize(2)
        assertThat(mobileBrands).allSatisfy { brand ->
            assertThat(brand.insiderLabel).isNull()
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `filtered components emit renderable product tiles when the renderable tile gate is on`(isWeb: Boolean) {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014, true)
        val faireSourceProducts = createAndOverrideFaireSourceProducts(2)

        val tiles = getFilteredComponentTiles(isWeb)

        assertThat(tiles).hasSize(2).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
        }
        assertThat(tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyInAnyOrderElementsOf(faireSourceProducts.map { it.id })
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `filtered components emit legacy product tiles when the renderable tile gate is off`(isWeb: Boolean) {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014, false)
        createAndOverrideFaireSourceProducts(2)

        val tiles = getFilteredComponentTiles(isWeb)

        assertThat(tiles).hasSize(2).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile ?: tile.productTile).isNotNull()
        }
    }

    @Test
    fun `impressions are recorded when the renderable tile gate is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014, true)
        val faireSourceProducts = createAndOverrideFaireSourceProducts(3)

        retailer.getFaireSourceShopProductFilteredComponents(GetFaireSourceShopPageFilteredComponentsRequest())

        assertImpressionLogging(faireSourceProducts)
    }

    @Test
    fun `refinements return unauthorized when retailer token is null`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        assertThatThrownBy {
            anonymousUserTester.getFaireSourceShopProductRefinements(GetFaireSourceShopPageRefinementsRequest())
        }.isUnauthorized()
    }

    @Test
    fun `refinements with blank query return menu and bar from the faire source catnav refinements`() {
        val refinementSections = listOf(MAKER_VALUE_REFINEMENT_SECTION)
        val refinementPills = listOf(ECO_FRIENDLY_REFINEMENT_PILL)
        searchServiceClient.overrideFilterSectionsForCategory(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(ECO_FRIENDLY_FILTER_KEY),
            filterSections = listOf(),
            refinementContainer = RefinementContainer(
                refinementSections = refinementSections,
                refinementPills = refinementPills,
            ),
        )
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(ECO_FRIENDLY_FILTER_KEY),
            results = List(3) { Token.generate() },
        )

        val response = retailer.getFaireSourceShopProductRefinements(
            GetFaireSourceShopPageRefinementsRequest(query = "  ", filterKeys = listOf(ECO_FRIENDLY_FILTER_KEY)),
        )

        with(response) {
            assertThat(bar!!.refinementPills).isEqualTo(refinementPills)
            assertThat(menu!!.sections.first().refinementPillList!!.refinementPills).isEqualTo(refinementPills)
            assertThat(menu!!.sections.drop(1)).isEqualTo(refinementSections)
            assertThat(totalProductsCount).isEqualTo(3L)
            assertThat(formattedTotalProductsCount).isEqualTo("3")
            assertThat(selectedKeyCount).isEqualTo(1)
        }
    }

    @Test
    fun `refinements with query force the faire source filter key without counting it`() {
        val query = "handmade candles"
        val refinementSections = listOf(MAKER_VALUE_REFINEMENT_SECTION)
        val refinementPills = listOf(ECO_FRIENDLY_REFINEMENT_PILL)
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = query,
            filterKeys = listOf(ECO_FRIENDLY_FILTER_KEY, FAIRE_SOURCE_FILTER_KEY),
            response = SearchProductFilterSectionsRpcResponse(
                totalProductsCount = 5L,
                refinementContainer = RefinementContainer(
                    refinementSections = refinementSections,
                    refinementPills = refinementPills,
                ),
            ),
        )

        val response = retailer.getFaireSourceShopProductRefinements(
            GetFaireSourceShopPageRefinementsRequest(query = query, filterKeys = listOf(ECO_FRIENDLY_FILTER_KEY)),
        )

        with(response) {
            assertThat(bar!!.refinementPills).isEqualTo(refinementPills)
            assertThat(menu!!.sections.drop(1)).isEqualTo(refinementSections)
            assertThat(totalProductsCount).isEqualTo(5L)
            assertThat(formattedTotalProductsCount).isEqualTo("5")
            assertThat(selectedKeyCount).isEqualTo(1)
        }
    }

    private fun getFilteredComponentTiles(isWeb: Boolean): List<Tile> {
        val request = GetFaireSourceShopPageFilteredComponentsRequest()
        val response = if (isWeb) {
            actionScopedRequestInformationProvider.asWebBrowser {
                retailer.getFaireSourceShopProductFilteredComponents(request)
            }
        } else {
            actionScopedRequestInformationProvider.asMobileClient {
                retailer.getFaireSourceShopProductFilteredComponents(request)
            }
        }
        return response.layoutComponents!!.components.mapNotNull { it.tileWrapperComponent?.tile }
    }

    private fun createFaireSourceProducts(count: Int): List<Token<PRODUCT>> =
        (1..count).map { index ->
            testSetupHelper.createProductForBrand(
                brandToken = testSetupHelper.createBrand().token,
                taxonomyType = "Test Product Type",
                name = "Faire source product $index",
                categories = listOf("home", "home|decor"),
            ).token
        }

    private fun overrideFaireSourceProducts(products: List<Token<PRODUCT>>) {
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(),
            results = products,
        )
    }

    private fun createAndOverrideFaireSourceProducts(count: Int): List<Token<PRODUCT>> {
        val products = createFaireSourceProducts(count)
        overrideFaireSourceProducts(products)
        return products
    }

    private fun assertValidFilteredComponentsResponse(
        response: GetFaireSourceShopPageFilteredComponentsResponse,
        expectedTotalResults: Long,
        expectedPageNumber: Long,
        expectedPageSize: Long,
    ) {
        assertThat(response.layoutComponents).isNotNull()
        assertThat(response.layoutComponents!!.layout).isNotNull()
        assertThat(response.layoutComponents!!.layout!!.flowLayout).isNotNull()
        assertThat(response.paginationData).isNotNull()
        assertThat(response.paginationData!!.totalResults).isEqualTo(expectedTotalResults)
        assertThat(response.paginationData!!.pageNumber).isEqualTo(expectedPageNumber)
        assertThat(response.paginationData!!.pageSize).isEqualTo(expectedPageSize)
        assertThat(response.formattedTotalResultsCount).isEqualTo(expectedTotalResults.toString())
        assertThat(response.aboveFilterBarLayoutComponents).isNull()
    }

    private fun assertComponentsContainProducts(
        components: List<Component>,
        expectedProducts: List<Token<PRODUCT>>,
    ) {
        val actualProductTokens = components.mapNotNull { component ->
            component.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token
        }
        val expectedProductTokens = expectedProducts.map { it.id }
        assertThat(actualProductTokens).containsExactlyInAnyOrderElementsOf(expectedProductTokens)
    }

    private fun assertImpressionLogging(productTokens: List<Token<PRODUCT>>) {
        // Verify impression request was recorded
        val impressionRequests = impressionTester.getImpressionRequests()
        assertThat(impressionRequests).hasSize(1)

        with(impressionRequests.single()) {
            assertThat(requestId).isNotNull()
            assertThat(path).isEqualTo("/api/v3/layout/faire-source-shop/filtered-components")
            assertThat(retailerToken).isEqualTo(retailer.token.id)
        }

        // Verify product impressions were recorded
        val productImpressions = impressionTester.getProductImpressions()
        if (productTokens.isEmpty()) {
            assertThat(productImpressions).isEmpty()
        } else {
            assertThat(productImpressions.mapToSet { it.requestId }).containsExactly(impressionRequests.single().requestId)
            assertThat(productImpressions.map { it.productToken.toToken<PRODUCT>() }).containsExactlyInAnyOrderElementsOf(productTokens)
        }
    }
}
