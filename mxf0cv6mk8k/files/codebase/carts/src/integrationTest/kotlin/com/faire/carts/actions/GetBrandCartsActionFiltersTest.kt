package com.faire.carts.actions

import com.faire.brands.BrandEvent
import com.faire.carts.BrandCartDetails
import com.faire.carts.BrandCartDetailsComputer
import com.faire.carts.CartSetting.CART_FILTER_SECTION_DISPLAY_ORDER
import com.faire.carts.CartSetting.ENABLE_CART_FILTER_IMPROVEMENTS_260202
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.GetBrandCartsAction.Companion.BRAND_CARTS_REQUEST_EVENT_KEY
import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.filter_sections.CartFilters.ON_SALE_VALUE
import com.faire.carts.filter_sections.CartFilters.SALE_PREFIX
import com.faire.carts.filter_sections.CartFilters.SAVED_FOR_LATER_KEY_PREFIX
import com.faire.carts.filter_sections.CartFilters.SAVED_FOR_LATER_VALUE
import com.faire.carts.filter_sections.CartFilters.SUBMITTED_FOR_REVIEW_ALL_CARTS_VALUE
import com.faire.carts.filter_sections.CartFilters.SUBMITTED_FOR_REVIEW_KEY_PREFIX
import com.faire.carts.filter_sections.CartFilters.SUBMITTED_FOR_REVIEW_VALUE
import com.faire.carts.filter_sections.CartFilters.USER_KEY_PREFIX
import com.faire.carts.filter_sections.cache.FilterCacheHitCountMetric
import com.faire.carts.filter_sections.cache.FilterCacheHitCountMetric.Labels.CACHE_HIT
import com.faire.carts.persistence.Cursor
import com.faire.carts.persistence.DbBrandCartDetails
import com.faire.carts.proto.CreateBrandCartReviewRequestEventRequest
import com.faire.carts.proto.CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.core.EncodedCursor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.protos.flatSubOptions
import com.faire.core.time.TestClock
import com.faire.events.EventSchemaTester
import com.faire.events.TestEventRecorder
import com.faire.persistence.Transactor
import com.faire.proto.carts.GetBrandCartPreviewsListResponse
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterOption.SelectionState.FULLY_SELECTED
import com.faire.proto.data.FilterOption.SelectionState.UNSELECTED
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FilterSection.FieldName.CART_ON_SALE
import com.faire.proto.data.FilterSection.FieldName.CART_SAVED_FOR_LATER
import com.faire.proto.data.FilterSection.FieldName.CART_SUBMITTED_FOR_REVIEW
import com.faire.proto.data.FilterSection.FieldName.USER
import com.faire.proto.event.EventSchema
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetBrandCartsActionFiltersTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var eventRecorder: TestEventRecorder

    @Inject
    private lateinit var eventSchemaTester: EventSchemaTester

    @Inject
    private lateinit var brandCartDetailsComputer: BrandCartDetailsComputer

    @Inject
    private lateinit var dbBrandCartDetailsFactory: DbBrandCartDetails.Factory

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var retailerSubUser: RetailerUserTester
    private lateinit var brands: List<BrandEvent>
    private lateinit var products: List<ProductEvent>
    private lateinit var productOptions: List<ProductOptionEvent>
    private lateinit var brandCartTokensByBrandToken: Map<Token<BRAND>, Token<BRAND_CART>>

    @BeforeEach
    fun setup() {
        eventSchemaTester.createEventSchemaDynamoTable()
        eventSchemaTester.createEventSchema(
            eventKey = BRAND_CARTS_REQUEST_EVENT_KEY,
            productArea = ProductArea.CART.name,
            name = "Brand Carts Request",
            action = EventSchema.Action.ACTION_UNKNOWN,
            parameters = listOf(
                EventSchema.TokenParameter("filter_keys", "Custom"),
                EventSchema.TokenParameter("query", "Custom"),
                EventSchema.TokenParameter("response_filter_option_keys", "Custom"),
            ),
        )
        eventRecorder.clearAll()
        retailerUserTester = retailerUserTesterFactory.create()
        retailerSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUserTester.retailerToken,
            cartToken = retailerUserTester.cartToken,
            firstName = "Sub",
            lastName = "User",
        )

        brands = List(2) { testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L) }
        products = brands.map { testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = it.token) }
        productOptions = products.map { testSetupHelper.createProductOption(productToken = it.token) }

        val response1 = retailerUserTester.addToCart(products[0], productOptions[0], 10)
        clock.advance(1, TimeUnit.MINUTES)
        val response2 = retailerSubUser.addToCart(products[1], productOptions[1], 10)

        brandCartTokensByBrandToken = (response1.brandCarts + response2.brandCarts).associate { brandCart ->
            brandCart.brandToken!!.toToken<BRAND>() to brandCart.token!!.toToken()
        }
    }

    @Test
    fun `collaborator filter`() {
        // Test no filters - should return all brand carts and all filter options
        val responseWithNoFilters = retailerUserTester.getBrandCarts(maxResults = 10)

        assertThat(responseWithNoFilters.brandCarts.map { it.brandToken })
            .containsExactlyInAnyOrderElementsOf(brands.map { it.token.id })

        with(responseWithNoFilters.filterSections.single { it.fieldName == USER }) {
            assertThat(options).hasSize(2)
            val optionsByKey = options.associateBy { it.key }

            val subUserOption = optionsByKey[CartFilters.buildOptionKey(USER_KEY_PREFIX, retailerSubUser.userToken.id)]
            assertThat(subUserOption!!.selectionState).isEqualTo(UNSELECTED)
            assertThat(subUserOption.resultsCount).isEqualTo(1L)

            val mainUserOption = optionsByKey[CartFilters.buildOptionKey(USER_KEY_PREFIX, retailerUserTester.userToken.id)]
            assertThat(mainUserOption!!.selectionState).isEqualTo(UNSELECTED)
            assertThat(mainUserOption.resultsCount).isEqualTo(1L)
        }

        val responseFilteredForSubUser = retailerUserTester.getBrandCarts(
            filterBrandCartsByKeys = listOf(CartFilters.buildOptionKey(USER_KEY_PREFIX, retailerSubUser.userToken.id)),
            maxResults = 10,
        )

        assertThat(responseFilteredForSubUser.brandCarts.single().brandToken).isEqualTo(brands[1].token.id)
        assertFilterSection(
            getCartResponse = responseFilteredForSubUser,
            fieldName = USER,
            expectedOptionKey = CartFilters.buildOptionKey(USER_KEY_PREFIX, retailerSubUser.userToken.id),
            expectedSelectionState = FULLY_SELECTED,
        )

        val responseFilteredForOwner = retailerUserTester.getBrandCarts(
            filterBrandCartsByKeys = listOf(CartFilters.buildOptionKey(USER_KEY_PREFIX, retailerUserTester.userToken.id)),
            maxResults = 10,
        )

        assertThat(responseFilteredForOwner.brandCarts.single().brandToken).isEqualTo(brands[0].token.id)
        assertFilterSection(
            getCartResponse = responseFilteredForOwner,
            fieldName = USER,
            expectedOptionKey = CartFilters.buildOptionKey(USER_KEY_PREFIX, retailerUserTester.userToken.id),
            expectedSelectionState = FULLY_SELECTED,
        )
    }

    @Test
    fun `collaborator filter options are sorted with current user first then alphabetical`() {
        val currentUserTester = retailerUserTesterFactory.create(firstName = "Mia", lastName = "Owner")
        val alphabeticallyFirstSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = currentUserTester.retailerToken,
            cartToken = currentUserTester.cartToken,
            firstName = "Aaron",
            lastName = "Alpha",
        )
        val alphabeticallyThirdSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = currentUserTester.retailerToken,
            cartToken = currentUserTester.cartToken,
            firstName = "Zoe",
            lastName = "Zeta",
        )

        val firstBrand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val firstProduct = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = firstBrand.token)
        val firstProductOption = testSetupHelper.createProductOption(productToken = firstProduct.token)
        currentUserTester.addToCart(firstProduct, firstProductOption, 10)

        val secondBrand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val secondProduct = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = secondBrand.token)
        val secondProductOption = testSetupHelper.createProductOption(productToken = secondProduct.token)
        alphabeticallyFirstSubUser.addToCart(secondProduct, secondProductOption, 10)

        val thirdBrand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val thirdProduct = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = thirdBrand.token)
        val thirdProductOption = testSetupHelper.createProductOption(productToken = thirdProduct.token)
        alphabeticallyThirdSubUser.addToCart(thirdProduct, thirdProductOption, 10)

        val response = currentUserTester.getBrandCarts(maxResults = 10)
        val collaboratorOptions = response.filterSections.single { it.fieldName == USER }.options

        assertThat(collaboratorOptions.map { it.key }).containsExactly(
            CartFilters.buildOptionKey(USER_KEY_PREFIX, currentUserTester.userToken.id),
            CartFilters.buildOptionKey(USER_KEY_PREFIX, alphabeticallyFirstSubUser.userToken.id),
            CartFilters.buildOptionKey(USER_KEY_PREFIX, alphabeticallyThirdSubUser.userToken.id),
        )
    }

    @Test
    fun `submitted for review filter`() {
        var responseFilteredForSubmittedForReview = retailerUserTester.getBrandCarts(
            filterBrandCartsByKeys = listOf(CartFilters.buildOptionKey(SUBMITTED_FOR_REVIEW_KEY_PREFIX, SUBMITTED_FOR_REVIEW_VALUE)),
            maxResults = 10,
        )

        assertThat(responseFilteredForSubmittedForReview.brandCarts).isEmpty()

        // Sub user submits the brand cart for review
        retailerSubUser.createBrandCartReviewRequest(
            brandToken = brands[1].token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(retailerUserTester.accountUserToken.id),
                brandTokens = listOf(brands[1].token.id),
            ),
        )

        // Test no filters - should return all brand carts and all filter options after review request
        val responseWithNoFilters = retailerUserTester.getBrandCarts(maxResults = 10)

        assertThat(responseWithNoFilters.brandCarts.map { it.brandToken })
            .containsExactlyInAnyOrderElementsOf(brands.map { it.token.id })

        with(responseWithNoFilters.filterSections.single { it.fieldName == CART_SUBMITTED_FOR_REVIEW }.options.single()) {
            assertThat(key).isEqualTo(CartFilters.buildOptionKey(SUBMITTED_FOR_REVIEW_KEY_PREFIX, SUBMITTED_FOR_REVIEW_VALUE))
            assertThat(selectionState).isEqualTo(UNSELECTED)
            assertThat(resultsCount).isEqualTo(1L)
        }

        responseFilteredForSubmittedForReview = retailerUserTester.getBrandCarts(
            filterBrandCartsByKeys = listOf(CartFilters.buildOptionKey(SUBMITTED_FOR_REVIEW_KEY_PREFIX, SUBMITTED_FOR_REVIEW_VALUE)),
            maxResults = 10,
        )

        with(responseFilteredForSubmittedForReview.brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brands[1].token.id)
        }

        assertFilterSection(
            getCartResponse = responseFilteredForSubmittedForReview,
            fieldName = CART_SUBMITTED_FOR_REVIEW,
            expectedOptionKey = CartFilters.buildOptionKey(SUBMITTED_FOR_REVIEW_KEY_PREFIX, SUBMITTED_FOR_REVIEW_VALUE),
            expectedSelectionState = FULLY_SELECTED,
        )

        val responseFilteredForAllCarts = retailerUserTester.getBrandCarts(
            filterBrandCartsByKeys = listOf(
                CartFilters.buildOptionKey(SUBMITTED_FOR_REVIEW_KEY_PREFIX, SUBMITTED_FOR_REVIEW_ALL_CARTS_VALUE),
            ),
            maxResults = 10,
        )

        assertThat(responseFilteredForAllCarts.brandCarts.map { it.brandToken })
            .containsExactlyInAnyOrderElementsOf(brands.map { it.token.id })

        assertFilterSection(
            getCartResponse = responseFilteredForAllCarts,
            fieldName = CART_SUBMITTED_FOR_REVIEW,
            expectedOptionKey = CartFilters.buildOptionKey(SUBMITTED_FOR_REVIEW_KEY_PREFIX, SUBMITTED_FOR_REVIEW_VALUE),
            expectedSelectionState = UNSELECTED,
        )
    }

    @Test
    fun `do not return filter sections if cart is empty`() {
        val emptyCartRetailer = retailerUserTesterFactory.create()
        retailerUserTesterFactory.createSubUser(
            retailerToken = emptyCartRetailer.retailerToken,
            cartToken = emptyCartRetailer.cartToken,
            firstName = "Sub",
            lastName = "User",
        )
        val response = emptyCartRetailer.getBrandCarts(maxResults = 10)

        assertThat(response.filterSections).isEmpty()
    }

    @Test
    fun `do not return submitted for review filter section if result count for filter is 0`() {
        val response = retailerUserTester.getBrandCarts(maxResults = 10)

        assertThat(response.filterSections.map { it.fieldName }).doesNotContain(CART_SUBMITTED_FOR_REVIEW)
    }

    @Test
    fun `do not return collaborator filter section if result count for filter is 0`() {
        val noCollaboratorsRetailerUser = retailerUserTesterFactory.create()
        noCollaboratorsRetailerUser.addToCart(products[0], productOptions[0], 10)
        val response = noCollaboratorsRetailerUser.getBrandCarts(maxResults = 10)

        assertThat(response.filterSections.map { it.fieldName }).doesNotContain(USER)
    }

    @Test
    fun `filters show all available options even when current page is limited by maxResults`() {
        // Use maxResults = 1 to only get one brand cart per page
        val response = retailerUserTester.getBrandCarts(maxResults = 1)

        // Should only return 1 brand cart due to pagination
        assertThat(response.brandCarts).hasSize(1)

        // But filters should still show all available options across all pages
        with(response.filterSections.single { it.fieldName == USER }) {
            assertThat(options).hasSize(2)
            val optionsByKey = options.associateBy { it.key }

            // Both user options should be present even though only 1 brand cart is on current page
            val subUserOption = optionsByKey[CartFilters.buildOptionKey(USER_KEY_PREFIX, retailerSubUser.userToken.id)]
            assertThat(subUserOption!!.selectionState).isEqualTo(UNSELECTED)
            assertThat(subUserOption.resultsCount).isEqualTo(1L)

            val mainUserOption = optionsByKey[CartFilters.buildOptionKey(USER_KEY_PREFIX, retailerUserTester.userToken.id)]
            assertThat(mainUserOption!!.selectionState).isEqualTo(UNSELECTED)
            assertThat(mainUserOption.resultsCount).isEqualTo(1L)
        }
    }

    @Test
    fun `filters are cached for subsequent page requests`() {
        // add a third brand cart, cursor is only returned if there is another page to load
        val brand3 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val product3 = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand3.token)
        val productOption3 = testSetupHelper.createProductOption(productToken = product3.token)

        clock.advance(1, TimeUnit.MINUTES)
        retailerUserTester.addToCart(product3, productOption3, 10)

        val response1 = retailerUserTester.getBrandCarts(maxResults = 1)
        assertThatMetric(FilterCacheHitCountMetric)
            .withLabels(CACHE_HIT withValue false)
            .hasCountOf(1)
        assertThatMetric(FilterCacheHitCountMetric)
            .withLabels(CACHE_HIT withValue true)
            .recordedNoMetrics()

        val response2 = retailerUserTester.getBrandCarts(maxResults = 1, cursor = response1.cursor)
        assertThatMetric(FilterCacheHitCountMetric)
            .withLabels(CACHE_HIT withValue false)
            .hasCountOf(1)
        assertThatMetric(FilterCacheHitCountMetric)
            .withLabels(CACHE_HIT withValue true)
            .hasCountOf(1)

        assertThat(EncodedCursor(response1.cursor!!).decode<Cursor>(gson).paginationId).isNotNull()
        assertThat(EncodedCursor(response1.cursor!!).decode<Cursor>(gson).paginationId)
            .isEqualTo(EncodedCursor(response2.cursor!!).decode<Cursor>(gson).paginationId)

        assertThat(response1.brandCarts.single().brandToken).isEqualTo(brand3.token.id)
        assertThat(response2.brandCarts.single().brandToken).isEqualTo(brands[1].token.id)

        assertThat(response1.filterSections).isNotEmpty()
        assertThat(response1.filterSections).isEqualTo(response2.filterSections)
    }

    @Test
    fun `saved for later filter is correctly returned`() {
        // Move one brand cart to saved for later
        retailerUserTester.updateBrandCartSavedForLater(brands[0].token)

        // Test no filters - should return all brand carts and saved for later filter option
        val responseWithNoFilters = retailerUserTester.getBrandCarts(maxResults = 10)

        assertThat(responseWithNoFilters.brandCarts).hasSize(2)
        assertThat(responseWithNoFilters.brandCarts.map { it.brandToken })
            .containsExactlyInAnyOrderElementsOf(brands.map { it.token.id })

        with(responseWithNoFilters.filterSections.single { it.fieldName == CART_SAVED_FOR_LATER }.options.single()) {
            assertThat(key).isEqualTo(CartFilters.buildOptionKey(SAVED_FOR_LATER_KEY_PREFIX, SAVED_FOR_LATER_VALUE))
            assertThat(selectionState).isEqualTo(UNSELECTED)
            assertThat(resultsCount).isEqualTo(1L)
        }

        // Test with saved for later filter applied
        val responseFilteredForSavedForLater = retailerUserTester.getBrandCarts(
            filterBrandCartsByKeys = listOf(CartFilters.buildOptionKey(SAVED_FOR_LATER_KEY_PREFIX, SAVED_FOR_LATER_VALUE)),
            maxResults = 10,
        )

        assertThat(responseFilteredForSavedForLater.brandCarts.single().brandToken).isEqualTo(brands[0].token.id)

        assertFilterSection(
            getCartResponse = responseFilteredForSavedForLater,
            fieldName = CART_SAVED_FOR_LATER,
            expectedOptionKey = CartFilters.buildOptionKey(SAVED_FOR_LATER_KEY_PREFIX, SAVED_FOR_LATER_VALUE),
            expectedSelectionState = FULLY_SELECTED,
        )
    }

    @Test
    fun `saved for later filter section is returned for retailer without sub users`() {
        val singleUserRetailerUserTester = retailerUserTesterFactory.create()
        singleUserRetailerUserTester.addToCart(products[0], productOptions[0], 10)
        singleUserRetailerUserTester.updateBrandCartSavedForLater(brands[0].token)
        val response = singleUserRetailerUserTester.getBrandCarts(maxResults = 10)

        // No brand carts are saved for later, so filter section should not be returned
        assertThat(response.filterSections.map { it.fieldName }).containsExactly(CART_SAVED_FOR_LATER)
    }

    @Test
    @RunJobs
    fun `on sale filter`() {
        testSetupHelper.createProductBrandPromo(
            productToken = products[0].token,
            brandToken = brands[0].token,
            code = "TESTSALE",
            discountBps = 25_00L,
        )

        // Test no filters - should return all brand carts
        val responseWithNoFilters = retailerUserTester.getBrandCarts(maxResults = 10)

        assertThat(responseWithNoFilters.brandCarts).hasSize(2)
        assertThat(responseWithNoFilters.brandCarts.map { it.brandToken })
            .containsExactlyInAnyOrderElementsOf(brands.map { it.token.id })

        with(responseWithNoFilters.filterSections.single { it.fieldName == CART_ON_SALE }.options.single()) {
            assertThat(key).isEqualTo(CartFilters.buildOptionKey(SALE_PREFIX, ON_SALE_VALUE))
            assertThat(selectionState).isEqualTo(UNSELECTED)
            assertThat(resultsCount).isEqualTo(1L)
        }

        // Test with filter applied - should only return brand carts with on sale items
        val responseFilteredForOnSale = retailerUserTester.getBrandCarts(
            filterBrandCartsByKeys = listOf(CartFilters.buildOptionKey(SALE_PREFIX, ON_SALE_VALUE)),
            maxResults = 10,
        )

        assertThat(responseFilteredForOnSale.brandCarts.single().brandToken).isEqualTo(brands[0].token.id)

        assertFilterSection(
            getCartResponse = responseFilteredForOnSale,
            fieldName = CART_ON_SALE,
            expectedOptionKey = CartFilters.buildOptionKey(SALE_PREFIX, ON_SALE_VALUE),
            expectedSelectionState = FULLY_SELECTED,
        )
    }

    @Test
    fun `on sale filter and count include contains_sale rows with migration default timing fields`() {
        transactor.callPrimary { session ->
            dbBrandCartDetailsFactory.create(
                session,
                BrandCartDetails(
                    brandCartToken = brandCartTokensByBrandToken.getValue(brands[0].token),
                    cartToken = retailerUserTester.cartToken,
                    brandToken = brands[0].token,
                    containsSale = true,
                    hasActiveTieredPromo = false,
                    hasOpenEndedPromo = false,
                    earliestPromoEndAt = null,
                    latestPromoEndAt = null,
                    latestPromoStartAt = null,
                    lastComputedAt = clock.currentDateTime(),
                ),
            )
        }

        val responseWithNoFilters = retailerUserTester.getBrandCarts(maxResults = 10)

        with(responseWithNoFilters.filterSections.single { it.fieldName == CART_ON_SALE }.options.single()) {
            assertThat(resultsCount).isEqualTo(1L)
        }

        val responseFilteredForOnSale = retailerUserTester.getBrandCarts(
            filterBrandCartsByKeys = listOf(CartFilters.buildOptionKey(SALE_PREFIX, ON_SALE_VALUE)),
            maxResults = 10,
        )

        assertThat(responseFilteredForOnSale.brandCarts.single().brandToken).isEqualTo(brands[0].token.id)
    }

    @Test
    fun `filter sections are returned if they are selected even if there are no results`() {
        val anotherRetailerSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUserTester.retailerToken,
            cartToken = retailerUserTester.cartToken,
            firstName = "Sub",
            lastName = "User 2",
        )
        // There are no brand carts that are saved for later or submitted for checkout
        val filteredResponse = retailerUserTester.getBrandCarts(
            filterBrandCartsByKeys = listOf(
                CartFilters.buildOptionKey(SAVED_FOR_LATER_KEY_PREFIX, SAVED_FOR_LATER_VALUE),
                CartFilters.buildOptionKey(SUBMITTED_FOR_REVIEW_KEY_PREFIX, SUBMITTED_FOR_REVIEW_VALUE),
                CartFilters.buildOptionKey(USER_KEY_PREFIX, anotherRetailerSubUser.userToken.id),
            ),
            maxResults = 10,
        )

        assertThat(filteredResponse.brandCarts).isEmpty()

        assertFilterSection(
            getCartResponse = filteredResponse,
            fieldName = CART_SAVED_FOR_LATER,
            expectedOptionKey = CartFilters.buildOptionKey(SAVED_FOR_LATER_KEY_PREFIX, SAVED_FOR_LATER_VALUE),
            expectedResultsCount = 0L,
            expectedSelectionState = FULLY_SELECTED,
        )
        assertFilterSection(
            getCartResponse = filteredResponse,
            fieldName = CART_SUBMITTED_FOR_REVIEW,
            expectedOptionKey = CartFilters.buildOptionKey(SUBMITTED_FOR_REVIEW_KEY_PREFIX, SUBMITTED_FOR_REVIEW_VALUE),
            expectedResultsCount = 0L,
            expectedSelectionState = FULLY_SELECTED,
        )
        assertFilterSection(
            getCartResponse = filteredResponse,
            fieldName = USER,
            expectedOptionKey = CartFilters.buildOptionKey(USER_KEY_PREFIX, anotherRetailerSubUser.userToken.id),
            expectedResultsCount = 0L,
            expectedSelectionState = FULLY_SELECTED,
        )
    }

    @Test
    fun `records filter usage event with filter keys and query`() {
        val appliedKeys = listOf(
            CartFilters.buildOptionKey(SAVED_FOR_LATER_KEY_PREFIX, SAVED_FOR_LATER_VALUE),
            CartFilters.buildOptionKey(SALE_PREFIX, ON_SALE_VALUE),
        )
        val response = retailerUserTester.getBrandCarts(
            filterBrandCartsByKeys = appliedKeys,
            query = "test query",
            maxResults = 10,
        )

        val expectedResponseFilterOptionKeys = response.filterSections
            .flatMap { it.options }
            .flatSubOptions()
            .mapNotNull { it.key }
            .joinToString(",")

        val event = eventRecorder.allRecordedEvents().single { it.eventKey == BRAND_CARTS_REQUEST_EVENT_KEY }
        assertThat(event.token1).isEqualTo(appliedKeys.joinToString(","))
        assertThat(event.token2).isEqualTo("test query")
        assertThat(event.token3).isEqualTo(expectedResponseFilterOptionKeys)
    }

    @Test
    fun `records filter usage event with empty filters and no query`() {
        val response = retailerUserTester.getBrandCarts(maxResults = 10)

        val expectedResponseFilterOptionKeys = response.filterSections
            .flatMap { it.options }
            .flatSubOptions()
            .mapNotNull { it.key }
            .joinToString(",")

        val event = eventRecorder.allRecordedEvents().single { it.eventKey == BRAND_CARTS_REQUEST_EVENT_KEY }
        assertThat(event.token1).isEmpty()
        assertThat(event.token2).isEmpty()
        assertThat(event.token3).isEqualTo(expectedResponseFilterOptionKeys)
    }

    @Test
    fun `does not record filter usage event for paginated requests`() {
        val firstPage = retailerUserTester.getBrandCarts(maxResults = 1)
        assertThat(firstPage.cursor).isNotNull()
        eventRecorder.clearAll()

        retailerUserTester.getBrandCarts(maxResults = 1, cursor = firstPage.cursor)

        assertThat(eventRecorder.allRecordedEvents()).noneMatch { it.eventKey == BRAND_CARTS_REQUEST_EVENT_KEY }
    }

    @Test
    @RunJobs
    fun `filter sections are returned in the configured display order`() {
        clock.advance(1, TimeUnit.MINUTES)
        retailerUserTester.addToCart(products[0], productOptions[0], 20)

        testSetupHelper.createProductBrandPromo(
            productToken = products[1].token,
            brandToken = brands[1].token,
            code = "SALE25",
            discountBps = 25_00L,
        )
        testSetupHelper.createBrandOrder(retailerUserTester.retailerToken, brands[1].token)

        brandCartDetailsComputer.updateBrandCartDetails(
            retailerUserTester.retailerToken,
            setOf(brands[0].token, brands[1].token),
        )

        retailerSubUser.createBrandCartReviewRequest(
            brandToken = brands[1].token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(retailerUserTester.accountUserToken.id),
                brandTokens = listOf(brands[1].token.id),
            ),
        )

        retailerUserTester.updateBrandCartSavedForLater(brands[0].token)

        val response = retailerUserTester.getBrandCarts(maxResults = 10)

        assertThat(response.filterSections.map { it.fieldName }).containsExactly(
            CART_ON_SALE,
            CART_SUBMITTED_FOR_REVIEW,
            CART_SAVED_FOR_LATER,
            USER,
        )

        settingsMutator.writeSingleValue(
            CART_FILTER_SECTION_DISPLAY_ORDER,
            listOf("USER", "CART_SAVED_FOR_LATER"),
        )

        val reorderedResponse = retailerUserTester.getBrandCarts(maxResults = 10)
        val reorderedFieldNames = reorderedResponse.filterSections.map { it.fieldName }

        assertThat(reorderedFieldNames.take(2)).containsExactly(USER, CART_SAVED_FOR_LATER)
        assertThat(reorderedFieldNames.drop(2)).containsExactlyInAnyOrder(
            CART_ON_SALE,
            CART_SUBMITTED_FOR_REVIEW,
        )
    }

    @Test
    fun `new filters are returned when ENABLE_CART_FILTER_IMPROVEMENTS_260202 is enabled and not returned when disabled`() {
        retailerUserTester.addToCart(products[0], productOptions[0], 20)

        testSetupHelper.createProductBrandPromo(
            productToken = products[1].token,
            brandToken = brands[1].token,
            code = "SALE25",
            discountBps = 25_00L,
        )
        testSetupHelper.createBrandOrder(retailerUserTester.retailerToken, brands[1].token)

        brandCartDetailsComputer.updateBrandCartDetails(
            retailerUserTester.retailerToken,
            setOf(brands[0].token, brands[1].token),
        )

        val responseWithSettingEnabled = retailerUserTester.getBrandCarts(maxResults = 10)

        assertThat(responseWithSettingEnabled.brandCarts).hasSize(2)
        assertThat(responseWithSettingEnabled.filterSections.map { it.fieldName }).contains(CART_ON_SALE)

        settingsMutator.writeSingleValue(ENABLE_CART_FILTER_IMPROVEMENTS_260202, false)

        val responseWithSettingDisabled = retailerUserTester.getBrandCarts(maxResults = 10)

        assertThat(responseWithSettingDisabled.brandCarts).hasSize(2)
        assertThat(responseWithSettingDisabled.filterSections.map { it.fieldName }).doesNotContain(CART_ON_SALE)
    }

    private fun assertFilterSection(
        getCartResponse: GetBrandCartPreviewsListResponse,
        fieldName: FilterSection.FieldName,
        expectedOptionKey: String,
        expectedResultsCount: Long = 1L,
        expectedSelectionState: FilterOption.SelectionState,
    ) {
        with(getCartResponse.filterSections.single { it.fieldName == fieldName }) {
            val selectedOption = options.single { it.selectionState == expectedSelectionState }
            assertThat(selectedOption.key).isEqualTo(expectedOptionKey)
            assertThat(selectedOption.resultsCount).isEqualTo(expectedResultsCount)
        }
    }
}
