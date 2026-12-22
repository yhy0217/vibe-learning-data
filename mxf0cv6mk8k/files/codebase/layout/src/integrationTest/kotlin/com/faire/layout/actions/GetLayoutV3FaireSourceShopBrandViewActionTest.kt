package com.faire.layout.actions

import com.faire.api.isUnauthorized
import com.faire.category.CategoryPathIdentifiers
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.filterNotNullKeys
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.Clock
import com.faire.events.ImpressionTester
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_SHOP_PAGE_SIZE
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.CONTROL_PAGE_SIZE
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.EXPANDED_PAGE_SIZE
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.GetFaireSourceShopPageBrandFilteredComponentsRequest
import com.faire.proto.data.GetFaireSourceShopPageBrandFilteredComponentsResponse
import com.faire.proto.data.GetFaireSourceShopPageBrandFiltersRequest
import com.faire.proto.data.GetFaireSourceShopPageBrandRefinementsRequest
import com.faire.proto.data.Membership
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RefinementPill
import com.faire.proto.data.RefinementSection
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.retailers.insider.MembershipEligibility
import com.faire.search.TestSearchServiceClient
import com.faire.settings.FulfilledByFaireSetting.ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD
import com.faire.settings.SettingsMutator
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ECO_FRIENDLY_FILTER_KEY = "maker_value:eco_friendly"

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetLayoutV3FaireSourceShopBrandViewActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    @Inject
    private lateinit var gson: Gson

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(FAIRE_SOURCE_SHOP_PAGE_SIZE, CONTROL_PAGE_SIZE.toLong())
    }

    @Test
    fun `can get faire source shop brand view layout`() {
        val viewLayout = retailer.getFaireSourceShopBrandViewLayout().viewLayout!!
        val viewLayoutRequestId = viewLayout.loggingData!!.requestId

        with(viewLayout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(DisplayPageType.FAIRE_SOURCE_SHOP_BRAND_VIEW)
            assertThat(containerIdentifier).isEqualTo("FAIRE_SOURCE_SHOP_BRAND_VIEW")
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
    fun `web faire source shop brand view layout does not set filter bar mode`() {
        val viewLayout = retailer.getFaireSourceShopBrandViewLayout().viewLayout!!

        val filterBarMode = viewLayout.content.single()
            .filterablePaginatedSection!!.filterBarConfiguration!!.filterBarMode
        assertThat(filterBarMode).isNull()
    }

    @Test
    fun `mobile faire source shop brand view layout does not set filter bar mode`() {
        val viewLayout = actionScopedRequestInformationProvider.asMobileClient {
            retailer.getFaireSourceShopBrandViewLayout().viewLayout!!
        }

        val filterBarMode = viewLayout.content.single()
            .filterablePaginatedSection!!.filterBarConfiguration!!.filterBarMode
        assertThat(filterBarMode).isNull()
    }

    @Test
    fun `returns empty response for filtered components when retailer token is null`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        val request = GetFaireSourceShopPageBrandFilteredComponentsRequest()

        assertThatThrownBy {
            anonymousUserTester.getFaireSourceShopBrandFilteredComponents(request)
        }.isUnauthorized()
    }

    @Test
    fun `returns filtered components correctly`() {
        val faireSourceBrandsTokens = List(3) { testSetupHelper.createBrand().token }
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = faireSourceBrandsTokens,
        )

        val request = GetFaireSourceShopPageBrandFilteredComponentsRequest()
        val response = retailer.getFaireSourceShopBrandFilteredComponents(request)

        assertValidFilteredComponentsResponse(
            response,
            expectedTotalResults = 3L,
            expectedPageNumber = 1L,
            expectedPageSize = CONTROL_PAGE_SIZE.toLong(),
        )

        val components = response.layoutComponents!!.components
        assertThat(components).hasSize(3)
        assertComponentsContainBrands(components, faireSourceBrandsTokens)
    }

    @Test
    fun `filtered component brand tiles hide the shared minimum when the shared minimum experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112, true)
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(75_00L, CurrencyUnit.USD))

        assertThat(getFaireSourceShopBrandTileMinimums()).containsOnly(null)
    }

    @Test
    fun `filtered component brand tiles return null brand minimums`() {
        settingsMutator.writeSingleValue(ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112, false)

        assertThat(getFaireSourceShopBrandTileMinimums()).containsOnly(null)
    }

    @Test
    fun `can get faire source shop brand filtered components paginated`() {
        val faireSourceBrandsTokens = List(5) { testSetupHelper.createBrand().token }
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = faireSourceBrandsTokens,
        )

        // Request 3/5 brands on the first page
        val firstPageRequest = GetFaireSourceShopPageBrandFilteredComponentsRequest(
            paginationData = RequestPaginationData(
                pageNumber = 1L,
                pageSize = 3L,
            ),
        )
        val firstPageResponse = retailer.getFaireSourceShopBrandFilteredComponents(firstPageRequest)

        // Request remaining 2/5 brands on the second page
        val secondPageRequest = GetFaireSourceShopPageBrandFilteredComponentsRequest(
            paginationData = RequestPaginationData(
                pageNumber = 2L,
                pageSize = 3L,
            ),
        )
        val secondPageResponse = retailer.getFaireSourceShopBrandFilteredComponents(secondPageRequest)

        assertValidFilteredComponentsResponse(firstPageResponse, expectedTotalResults = 5L, expectedPageNumber = 1L, expectedPageSize = 3L)
        assertValidFilteredComponentsResponse(secondPageResponse, expectedTotalResults = 5L, expectedPageNumber = 2L, expectedPageSize = 3L)

        val firstPageComponents = firstPageResponse.layoutComponents!!.components
        assertThat(firstPageComponents).hasSize(3)
        val secondPageComponents = secondPageResponse.layoutComponents!!.components
        assertThat(secondPageComponents).hasSize(2)

        val firstPageTokens = firstPageComponents.mapNotNull { component ->
            component.tileWrapperComponent?.tile?.brandTile?.brand?.token
        }
        val secondPageTokens = secondPageComponents.mapNotNull { component ->
            component.tileWrapperComponent?.tile?.brandTile?.brand?.token
        }

        val allComponents = firstPageComponents + secondPageComponents
        assertComponentsContainBrands(allComponents, faireSourceBrandsTokens)

        // No overlap between pages
        assertThat(firstPageTokens.intersect(secondPageTokens.toSet())).isEmpty()
    }

    @Test
    fun `filtered components uses default page size from setting when pagination data is not provided`() {
        val customPageSize = 2L
        settingsMutator.writeSingleValue(FAIRE_SOURCE_SHOP_PAGE_SIZE, customPageSize)

        val faireSourceBrandsTokens = List(3) { testSetupHelper.createBrand().token }
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = faireSourceBrandsTokens,
        )

        val request = GetFaireSourceShopPageBrandFilteredComponentsRequest()
        val response = retailer.getFaireSourceShopBrandFilteredComponents(request)

        assertValidFilteredComponentsResponse(
            response,
            expectedTotalResults = 3L,
            expectedPageNumber = 1L,
            expectedPageSize = customPageSize,
        )
    }

    @Test
    fun `returns filtered components with multiple filter keys`() {
        val ecoFriendlyHomeDecorBrands = List(2) { testSetupHelper.createBrand().token }
        val otherBrands = List(3) { testSetupHelper.createBrand().token }
        val allBrands = ecoFriendlyHomeDecorBrands + otherBrands

        val homeDecorCategoryFilter = "category:home|decor"
        val ecoFriendlyFilter = "maker_value:eco_friendly"

        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = allBrands,
        )

        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = ecoFriendlyHomeDecorBrands,
            filterKeys = listOf(homeDecorCategoryFilter, ecoFriendlyFilter),
        )

        val filteredRequest = GetFaireSourceShopPageBrandFilteredComponentsRequest(
            filterKeys = listOf(homeDecorCategoryFilter, ecoFriendlyFilter),
        )
        val filteredResponse = retailer.getFaireSourceShopBrandFilteredComponents(filteredRequest)

        assertValidFilteredComponentsResponse(
            filteredResponse,
            expectedTotalResults = 2L,
            expectedPageNumber = 1L,
            expectedPageSize = CONTROL_PAGE_SIZE.toLong(),
        )

        val components = filteredResponse.layoutComponents!!.components
        assertThat(components).hasSize(2)
        assertComponentsContainBrands(components, ecoFriendlyHomeDecorBrands)
    }

    @Test
    fun `get filters returns unauthorized when retailer token is null`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        val request = GetFaireSourceShopPageBrandFiltersRequest()
        assertThatThrownBy {
            anonymousUserTester.getFaireSourceShopBrandFilters(request)
        }.isUnauthorized()
    }

    @Test
    fun `get filters returns empty filter sections when no brand filters are available`() {
        searchServiceClient.overrideBrandFilterSectionsForCatNav(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterSections = listOf(),
            totalBrandsCount = 0L,
        )
        val request = GetFaireSourceShopPageBrandFiltersRequest()
        val response = retailer.getFaireSourceShopBrandFilters(request)

        assertThat(response.filterSections).isEmpty()
        assertThat(response.totalResultsCount).isEqualTo(0)
        assertThat(response.formattedTotalResultsCount).isEqualTo("0")
    }

    @Test
    fun `get filters returns correct filters based on category filter request parameter`() {
        // Define filter keys and options to be used in test setup
        val homeDecorCategoryFilter = "category:home|decor"
        val makerValueFilterOptions = listOf(
            FilterOption(key = "maker_value:eco_friendly"),
            FilterOption(key = "maker_value:hand_made"),
        )

        // Create 4 brands: 2 in "home|decor" category, 2 in other categories
        val homeDecorBrands = List(2) { testSetupHelper.createBrand().token }
        val otherBrands = List(2) { testSetupHelper.createBrand().token }
        val allBrands = homeDecorBrands + otherBrands

        // Configure which brands are returned for unfiltered vs filtered requests
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = allBrands,
        )
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = homeDecorBrands,
            filterKeys = listOf(homeDecorCategoryFilter),
        )

        // Configure available filter sections for unfiltered vs filtered requests
        searchServiceClient.overrideBrandFilterSectionsForCatNav(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterSections = listOf(
                FilterSection(options = makerValueFilterOptions, fieldName = FilterSection.FieldName.MAKER_VALUE),
                FilterSection(options = listOf(FilterOption(key = homeDecorCategoryFilter)), fieldName = FilterSection.FieldName.CATEGORY),
            ),
            totalBrandsCount = 4L,
        )
        searchServiceClient.overrideBrandFilterSectionsForCatNav(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(homeDecorCategoryFilter),
            filterSections = listOf(
                FilterSection(options = listOf(FilterOption(key = homeDecorCategoryFilter)), fieldName = FilterSection.FieldName.CATEGORY),
            ),
            totalBrandsCount = 2L,
        )

        // Verify unfiltered request returns all filter sections
        val noFilterResponse = retailer.getFaireSourceShopBrandFilters(
            GetFaireSourceShopPageBrandFiltersRequest(),
        )
        assertThat(noFilterResponse.filterSections.map { it.fieldName }).containsExactlyInAnyOrder(
            FilterSection.FieldName.CATEGORY,
            FilterSection.FieldName.MAKER_VALUE,
        )
        assertThat(noFilterResponse.totalResultsCount).isEqualTo(4)
        assertThat(noFilterResponse.formattedTotalResultsCount).isEqualTo("4")

        // Verify filtered request returns only matching category filter section
        val filteredResponse = retailer.getFaireSourceShopBrandFilters(
            GetFaireSourceShopPageBrandFiltersRequest(filterKeys = listOf(homeDecorCategoryFilter)),
        )
        assertThat(filteredResponse.filterSections.map { it.fieldName }).containsExactly(FilterSection.FieldName.CATEGORY)
        assertThat(filteredResponse.totalResultsCount).isEqualTo(2)
        assertThat(filteredResponse.formattedTotalResultsCount).isEqualTo("2")
    }

    @Test
    fun `get refinements returns unauthorized when retailer token is null`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        assertThatThrownBy {
            anonymousUserTester.getFaireSourceShopBrandRefinements(GetFaireSourceShopPageBrandRefinementsRequest())
        }.isUnauthorized()
    }

    @Test
    fun `get refinements returns menu and bar from the faire source brand refinements`() {
        val refinementSections = listOf(
            RefinementSection(
                singleSelect = RefinementSection.SingleSelect(),
                fieldName = FilterSection.FieldName.MAKER_VALUE,
            ),
        )
        val containerPills = listOf(
            RefinementPill(
                toggle = RefinementPill.Toggle(
                    key = ECO_FRIENDLY_FILTER_KEY,
                    displayName = "Eco-friendly",
                    state = RefinementPill.State.SELECTED,
                ),
                fieldName = FilterSection.FieldName.MAKER_VALUE,
            ),
        )
        searchServiceClient.overrideBrandFilterSectionsForCatNav(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(ECO_FRIENDLY_FILTER_KEY),
            filterSections = listOf(),
            totalBrandsCount = 4L,
            refinementContainer = RefinementContainer(
                refinementSections = refinementSections,
                refinementPills = containerPills,
            ),
        )

        val response = retailer.getFaireSourceShopBrandRefinements(
            GetFaireSourceShopPageBrandRefinementsRequest(filterKeys = listOf(ECO_FRIENDLY_FILTER_KEY)),
        )

        with(response) {
            assertThat(bar!!.refinementPills).isEqualTo(containerPills)
            assertThat(menu!!.sections.first().refinementPillList!!.refinementPills).isEqualTo(containerPills)
            assertThat(menu!!.sections.drop(1)).isEqualTo(refinementSections)
            assertThat(totalResultsCount).isEqualTo(4)
            assertThat(formattedTotalResultsCount).isEqualTo("4")
            assertThat(selectedKeyCount).isEqualTo(1)
        }
    }

    @Test
    fun `impression requests are recorded when brands are returned`() {
        val faireSourceBrandsTokens = List(3) { testSetupHelper.createBrand().token }
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = faireSourceBrandsTokens,
        )

        val request = GetFaireSourceShopPageBrandFilteredComponentsRequest()
        val response = retailer.getFaireSourceShopBrandFilteredComponents(request)

        // Validate response contents
        val responseComponents = response.layoutComponents!!.components
        val responseRequestId = responseComponents.first().loggingData?.requestId
        val responseImpressionIdsByBrandToken = responseComponents.associate { component ->
            val brand = component.tileWrapperComponent?.tile?.brandTile?.brand
            brand?.token to brand?.impressionId
        }.filterNotNullKeys()

        assertThat(responseRequestId).isNotNull()
        assertThat(responseComponents).hasSize(3)
        assertThat(responseImpressionIdsByBrandToken.keys).containsExactlyInAnyOrderElementsOf(
            faireSourceBrandsTokens.map { it.id },
        )

        // Validate impression request logs
        val impressionRequest = impressionTester.getImpressionRequests().single()
        with(impressionRequest) {
            assertThat(requestId).isEqualTo(responseRequestId)
            assertThat(path).isEqualTo("/api/v3/layout/faire-source-shop/brand-filtered-components")
            assertThat(retailerToken).isEqualTo(retailer.token.id)
        }

        // Validate brand impression logs
        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions).hasSize(3)
        assertThat(brandImpressions).allSatisfy { impression ->
            assertThat(impression.requestId).isEqualTo(responseRequestId)
            assertThat(impression.brandToken).isIn(faireSourceBrandsTokens.map { it.id })
            assertThat(impression.path).isEqualTo("/api/v3/layout/faire-source-shop/brand-filtered-components")
            assertThat(impression.retailerToken).isEqualTo(retailer.token.id)
            assertThat(impression.dataFetchCandidateId).isEqualTo(responseImpressionIdsByBrandToken[impression.brandToken])
        }
    }

    @Test
    fun `no brand impressions recorded when no brands are returned`() {
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = listOf(),
        )

        val request = GetFaireSourceShopPageBrandFilteredComponentsRequest()
        retailer.getFaireSourceShopBrandFilteredComponents(request)

        val impressionRequest = impressionTester.getImpressionRequests().single()
        with(impressionRequest) {
            assertThat(requestId).isNotNull()
            assertThat(path).isEqualTo("/api/v3/layout/faire-source-shop/brand-filtered-components")
            assertThat(retailerToken).isEqualTo(retailer.token.id)
        }

        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions).isEmpty()
    }

    @Test
    fun `does not include market banner when no market event is active`() {
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = listOf(),
        )

        val request = GetFaireSourceShopPageBrandFilteredComponentsRequest()
        val response = retailer.getFaireSourceShopBrandFilteredComponents(request)

        assertThat(response.aboveFilterBarLayoutComponents).isNull()
    }

    @Test
    fun `includes market banner in above filter bar components when market event is active`() {
        testSetupHelper.createPromotionalEvent(
            startAt = clock.currentDateTime().minusDays(5),
            endAt = clock.currentDateTime().plusDays(5),
        )

        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = listOf(),
        )

        val request = GetFaireSourceShopPageBrandFilteredComponentsRequest()

        val webResponse = actionScopedRequestInformationProvider.asWebBrowser {
            retailer.getFaireSourceShopBrandFilteredComponents(request)
        }
        assertMarketBannerComponent(
            response = webResponse,
            expectedTitle = "<b>Faire Market specials are here!</b> Promotions vary by brand.",
        )

        val mobileResponse = actionScopedRequestInformationProvider.asMobileClient {
            retailer.getFaireSourceShopBrandFilteredComponents(request)
        }
        assertMarketBannerComponent(
            response = mobileResponse,
            expectedTitle = "Faire Market specials are here! Promotions vary by brand.",
        )
    }

    @Test
    fun `filtered components hide faireSourceLabel`() {
        membershipUtils.enrollInInsider(retailer.token, MembershipEligibility.NAM_V4_LOW)

        val faireSourceBrandsTokens = List(2) {
            testSetupHelper.createBrand(
                fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
            ).token
        }
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = faireSourceBrandsTokens,
        )

        val response = retailer.getFaireSourceShopBrandFilteredComponents(GetFaireSourceShopPageBrandFilteredComponentsRequest())
        val brands = response.layoutComponents!!.components.mapNotNull { it.tileWrapperComponent?.tile?.brandTile?.brand }
        assertThat(brands).hasSize(2)
        assertThat(brands).allSatisfy { brand ->
            assertThat(brand.faireSourceLabel).isNull()
        }
    }

    @Test
    fun `filtered components hide insiderLabel`() {
        membershipUtils.enrollInInsider(retailer.token, MembershipEligibility.NAM_V4_LOW)

        val faireSourceBrandsTokens = List(2) {
            val brandToken = testSetupHelper.createBrand(
                fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
            ).token
            testSetupHelper.addInsiderBenefitsForRetailer(
                retailerToken = retailer.token,
                brandToken = brandToken,
                freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
            )
            brandToken
        }
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = faireSourceBrandsTokens,
        )

        val response = retailer.getFaireSourceShopBrandFilteredComponents(GetFaireSourceShopPageBrandFilteredComponentsRequest())
        val brands = response.layoutComponents!!.components.mapNotNull { it.tileWrapperComponent?.tile?.brandTile?.brand }
        assertThat(brands).hasSize(2)
        assertThat(brands).allSatisfy { brand ->
            assertThat(brand.insiderLabel).isNull()
        }
    }

    @Test
    fun `brand filtered components caps oversized page size to control template capacity`() {
        val faireSourceBrandsTokens = List(40) { testSetupHelper.createBrand().token }
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = faireSourceBrandsTokens,
        )

        TestErrorAppender.removeMessagesContaining("Component unused in SDUI Layout")

        val response = retailer.getFaireSourceShopBrandFilteredComponents(
            GetFaireSourceShopPageBrandFilteredComponentsRequest(
                paginationData = RequestPaginationData(
                    pageNumber = 1L,
                    pageSize = 40L,
                ),
            ),
        )

        assertValidFilteredComponentsResponse(
            response,
            expectedTotalResults = 40L,
            expectedPageNumber = 1L,
            expectedPageSize = CONTROL_PAGE_SIZE.toLong(),
        )
        assertThat(response.layoutComponents!!.components).hasSize(CONTROL_PAGE_SIZE)
        assertThat(TestErrorAppender.takeEntries()).isEmpty()

        val recordedRequest = gson.fromJson(
            impressionTester.getImpressionRequests().single().request,
            GetFaireSourceShopPageBrandFilteredComponentsRequest::class.java,
        )
        assertThat(recordedRequest.paginationData!!.pageSize).isEqualTo(CONTROL_PAGE_SIZE.toLong())
        assertThat(recordedRequest.paginationData!!.pageNumber).isEqualTo(1L)
    }

    @Test
    fun `brand filtered components uses expanded template for page size 45`() {
        val faireSourceBrandsTokens = List(EXPANDED_PAGE_SIZE) { testSetupHelper.createBrand().token }
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = faireSourceBrandsTokens,
        )

        TestErrorAppender.removeMessagesContaining("Component unused in SDUI Layout")

        val response = retailer.getFaireSourceShopBrandFilteredComponents(
            GetFaireSourceShopPageBrandFilteredComponentsRequest(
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
            expandedColumns = true,
        )
        assertThat(response.layoutComponents!!.components).hasSize(EXPANDED_PAGE_SIZE)
        assertThat(TestErrorAppender.takeEntries()).isEmpty()
    }

    private fun assertMarketBannerComponent(
        response: GetFaireSourceShopPageBrandFilteredComponentsResponse,
        expectedTitle: String,
    ) {
        assertThat(response.aboveFilterBarLayoutComponents).isNotNull()
        assertThat(response.aboveFilterBarLayoutComponents!!.components).hasSize(1)

        val marketBannerComponent = response.aboveFilterBarLayoutComponents!!.components.single()
        with(marketBannerComponent) {
            assertThat(headerComponent!!.title!!.text).isEqualTo(expectedTitle)
            assertThat(headerComponent!!.title!!.prefixElement!!.icon!!.type).isEqualTo(FaireIcon.Type.FAIRE_SUMMER_MARKET)
            assertThat(headerComponent!!.title!!.style!!.color!!.name).isEqualTo("CORE_TEXT_PRIMARY_INVERSE")
            assertThat(style!!.backgroundColor!!.name).isEqualTo("CORE_SURFACE_PRIMARY_MARKET")
            assertThat(loggingData).isNotNull()
        }
    }

    private fun assertValidFilteredComponentsResponse(
        response: GetFaireSourceShopPageBrandFilteredComponentsResponse,
        expectedTotalResults: Long,
        expectedPageNumber: Long,
        expectedPageSize: Long,
        expandedColumns: Boolean = false,
    ) {
        val expectedDesktopWidth = if (expandedColumns) 20.0f else 25.0f
        val responsiveComponentLayoutConfigs = response.layoutComponents!!
            .layout!!
            .flowLayout!!
            .responsiveComponentLayoutConfigs!!
        with(responsiveComponentLayoutConfigs) {
            assertThat(this.xLargeAndAbove.first().componentWidth).isEqualTo(expectedDesktopWidth)
            assertThat(this.desktopAndAbove.first().componentWidth).isEqualTo(expectedDesktopWidth)
            assertThat(this.tabletAndAbove.first().componentWidth).isEqualTo(25.0f)
            assertThat(this.mobileAndAbove.first().componentWidth).isEqualTo(50.0f)
        }

        with(response.paginationData!!) {
            assertThat(totalResults).isEqualTo(expectedTotalResults)
            assertThat(pageNumber).isEqualTo(expectedPageNumber)
            assertThat(pageSize).isEqualTo(expectedPageSize)
        }

        assertThat(response.formattedTotalResultsCount).isEqualTo(expectedTotalResults.toString())

        assertThat(response.aboveFilterBarLayoutComponents).isNull()

        val brandTileVariants = response
            .layoutComponents!!
            .components
            .mapToSet { it.tileWrapperComponent?.tile?.brandTile?.variant }
        assertThat(brandTileVariants).containsExactly(Tile.SduiBrandTileVariant.DEFAULT_BRAND_TILE)
    }

    private fun assertComponentsContainBrands(
        components: List<Component>,
        expectedBrands: List<Token<BRAND>>,
    ) {
        val actualBrandTokens = components.mapNotNull { component ->
            component.tileWrapperComponent?.tile?.brandTile?.brand?.token
        }
        val expectedBrandTokens = expectedBrands.mapToSet { it.id }
        assertThat(actualBrandTokens).containsExactlyInAnyOrderElementsOf(expectedBrandTokens)
    }

    private fun getFaireSourceShopBrandTileMinimums(): List<FaireMoney?> {
        testSetupHelper.updateRetailer(retailer.token) { event ->
            event.copy(latestMembership = Membership(state = Membership.State.ACTIVE))
        }

        val faireSourceBrandsTokens = List(3) {
            val brandToken = testSetupHelper.createBrand(
                fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
            ).token
            testSetupHelper.addInsiderBenefitsForRetailer(
                retailerToken = retailer.token,
                brandToken = brandToken,
                freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_STATE,
            )
            brandToken
        }
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            brandTokens = faireSourceBrandsTokens,
        )

        val request = GetFaireSourceShopPageBrandFilteredComponentsRequest()
        val response = retailer.getFaireSourceShopBrandFilteredComponents(request)

        val components = response.layoutComponents!!.components
        assertThat(components).hasSize(3)

        return components.map { it.tileWrapperComponent!!.tile!!.brandTile!!.brand!!.minimumOrderAmount }
    }
}
