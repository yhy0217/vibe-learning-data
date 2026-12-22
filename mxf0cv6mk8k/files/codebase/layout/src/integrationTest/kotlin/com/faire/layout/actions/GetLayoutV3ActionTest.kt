package com.faire.layout.actions

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.category.CategoryPathIdentifiers
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.EventSchemaTester
import com.faire.events.TestEventRecorder
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.server_driven_ui_converters.components.SDUIHeaderComponentConverter.Companion.CATEGORY_PAGE_EMPTY_FILTERABLE_PRODUCT_GRID
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.LayoutElement.Type.SIMPLE_TEXT_BANNER
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.TextStyleType.PARAGRAPH
import com.faire.proto.event.EventSchema
import com.faire.scenario.TestScenarioRunner
import com.faire.search.ProductCatNavApiInteractionRecorder.Companion.CATEGORIES_PRODUCT_CAT_NAV_EMPTY_STATE_EVENT
import com.faire.search.RetailerCatnavEngagementEvent
import com.faire.search.TestSearchServiceClient
import com.faire.search.elasticsearch.indexableproduct.MakerMinimumRange
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import com.faire.search.options.MakerValueOption
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * These tests are ported from monolith's LayoutApiV2Test.
 *
 * The test function names here match the ones in LayoutApiV2Test so we can track what test coverage is ported.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class GetLayoutV3ActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var filterFactory: SupportedCatNavFilterKeyFactory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var eventSchemaTester: EventSchemaTester

    @Inject
    private lateinit var eventRecorder: TestEventRecorder

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var usMidPricePointBrand: BrandEvent
    private lateinit var canMidPricePointBrand: BrandEvent
    @BeforeEach
    fun beforeEach() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailerUser = retailerUserTesterFactory.create()
        usMidPricePointBrand = testSetupHelper.createBrand(madeInCountry = Country.USA)
        canMidPricePointBrand = testSetupHelper.createBrand(madeInCountry = Country.CAN)
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
    }

    @Test
    fun `getSDUIFilters endpoint work as expected`() {
        val categoryPathIdentifier = "pets|cats"
        val doNotExistPathIdentifier = "pets|dogs"
        val makerValueFilter = filterFactory.withMakerValue(MakerValueOption.EcoFriendly)
        searchServiceClient.overrideFilterSectionsForCategory(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(makerValueFilter.filterKey),
            filterSections = listOf(
                FilterSection(
                    options = listOf(
                        FilterOption(
                            key = MakerValueOption.EcoFriendly.key,
                            resultsCount = 3L,
                        ),
                        FilterOption(
                            key = MakerValueOption.HandMade.key,
                            resultsCount = 0L,
                        ),
                    ),
                    fieldName = FilterSection.FieldName.MAKER_VALUE,
                ),
            ),
        )
        searchServiceClient.overrideProducts(
            categoryPathIdentifier,
            listOf(makerValueFilter.filterKey),
            List(3) { Token.generate() },
        )

        val responseExistCat = retailerUser.getSDUIFilters(
            categoryPathIdentifier,
            filterKeys = listOf(makerValueFilter.filterKey),
        )

        with(responseExistCat.filterSections.single { it.fieldName == FilterSection.FieldName.MAKER_VALUE }.options) {
            assertThat(this.single { it.key == "maker_value:eco_friendly" }.resultsCount).isEqualTo(3L)
            assertThat(this.filterNot { it.key == "maker_value:eco_friendly" }.map { it.resultsCount }).containsOnly(0L)
        }
        assertThat(responseExistCat.totalResultsCount).isEqualTo(3L)
        assertThat(responseExistCat.formattedTotalResultsCount).isEqualTo("3")

        val responseNotExistCat = retailerUser.getSDUIFilters(
            doNotExistPathIdentifier,
            filterKeys = listOf(makerValueFilter.filterKey),
        )

        assertThat(
            responseNotExistCat.filterSections
                .singleOrNull { it.fieldName == FilterSection.FieldName.MAKER_VALUE },
        )
            .isNull()
        assertThat(responseNotExistCat.totalResultsCount).isEqualTo(0)
        assertThat(responseNotExistCat.formattedTotalResultsCount).isEqualTo("0")
    }

    @Test
    fun `getSDUIFilters work as expected with MakerLowMinimum`() {
        val categoryPathIdentifier = "pets|dogs"
        val makerMinimumFilter = filterFactory.withMakerLowMinimum(MakerMinimumRange.LESS_OR_EQUAL_TO_100_CAD)

        val expectedResults = List<Token<PRODUCT>>(3) { Token.generate() }

        assertThat(makerMinimumFilter.filterKey).startsWith("maker_low_minimum:")

        searchServiceClient.overrideProducts(
            categoryPathIdentifier,
            listOf(makerMinimumFilter.filterKey),
            expectedResults,
        )

        val responseExistCat = retailerUser.getSDUIFilters(
            categoryPathIdentifier,
            filterKeys = listOf(makerMinimumFilter.filterKey),
        )
        assertThat(responseExistCat.totalResultsCount).isEqualTo(expectedResults.size.toLong())
    }

    @Test
    fun `getSDUIFilteredComponents empty results behaviour - no filters`() {
        // web
        val webEmptyResponse = retailerUser.getSDUIFilteredComponents(
            pathIdentity = "women|apparel|outerwear",
            pageNumber = 1L,
            pageSize = 10L,
        )
        assertCatNavProductSearchEmptyState(
            component = webEmptyResponse.layoutComponents!!.components.single {
                it.loggingData?.componentType == SIMPLE_TEXT_BANNER.toString()
            },
            withFilters = false,
            isMobileApp = false,
        )

        // mobile
        val mobileEmptyResponse = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSDUIFilteredComponents(
                pathIdentity = "women|apparel|outerwear",
                pageNumber = 1L,
                pageSize = 10L,
            )
        }
        assertCatNavProductSearchEmptyState(
            component = mobileEmptyResponse.layoutComponents!!.components.single {
                it.loggingData?.componentType == SIMPLE_TEXT_BANNER.toString()
            },
            withFilters = false,
            isMobileApp = true,
        )
    }

    @Test
    fun `getSDUIFilteredComponents empty results behaviour - with filters`() {
        val makerValueFilter = filterFactory.withMakerValue(MakerValueOption.EcoFriendly)

        // web
        val webEmptyResponse = retailerUser.getSDUIFilteredComponents(
            pathIdentity = "women|apparel|outerwear",
            pageNumber = 1L,
            pageSize = 10L,
            filterKeys = listOf(makerValueFilter.filterKey),
        )
        assertCatNavProductSearchEmptyState(
            component = webEmptyResponse.layoutComponents!!.components.single {
                it.loggingData?.componentType == SIMPLE_TEXT_BANNER.toString()
            },
            withFilters = true,
            isMobileApp = false,
        )

        // mobile
        val mobileEmptyResponse = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSDUIFilteredComponents(
                pathIdentity = "women|apparel|outerwear",
                pageNumber = 1L,
                pageSize = 10L,
                filterKeys = listOf(makerValueFilter.filterKey),
            )
        }
        assertCatNavProductSearchEmptyState(
            component = mobileEmptyResponse.layoutComponents!!.components.single {
                it.loggingData?.componentType == SIMPLE_TEXT_BANNER.toString()
            },
            withFilters = true,
            isMobileApp = true,
        )
    }

    @Test
    fun `getSDUIFilterComponents and getSDUIFilters work with gtin filter`() {
        val gtinToggleFilterKey = "gtin:has_gtins"
        val products = setUpProducts(10)
        val categoryPathIdentifier = "women|apparel|outerwear"
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(gtinToggleFilterKey),
            results = products,
        )

        val getFiltersResponse = retailerUser.getSDUIFilters(
            categoryPathIdentifier,
            filterKeys = listOf(gtinToggleFilterKey),
        )
        assertThat(getFiltersResponse.totalResultsCount).isEqualTo(10)

        val getComponentResponse = retailerUser.getSDUIFilteredComponents(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(gtinToggleFilterKey),
            pageNumber = 1L,
            pageSize = 10,
        )
        assertThat(getComponentResponse.paginationData!!.totalResults).isEqualTo(10)
    }

    @Test
    fun `getSDUIFilterComponents and getSDUIFilters work with category filters for Faire Source Hub`() {
        val categoryFilterKey = "category:women|apparel|outerwear"
        setUpProducts(1)

        val getFiltersResponse = retailerUser.getSDUIFilters(
            pathIdentity = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(categoryFilterKey),
        )
        assertThat(getFiltersResponse.totalResultsCount).isEqualTo(1)

        val getComponentResponse = retailerUser.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(categoryFilterKey),
            pageNumber = 1L,
            pageSize = 10,
        )
        assertThat(getComponentResponse.paginationData!!.totalResults).isEqualTo(1)
    }

    @Test
    fun `getSDUIFilterComponents and getSDUIFilters work with new to you filter`() {
        val newToYouFilterKey = "new_to_you:is_new_to_you"
        val products = setUpProducts(10)
        val categoryPathIdentifier = "women|apparel|outerwear"
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(newToYouFilterKey),
            results = products,
        )

        val getFiltersResponse = retailerUser.getSDUIFilters(
            categoryPathIdentifier,
            filterKeys = listOf(newToYouFilterKey),
        )
        assertThat(getFiltersResponse.totalResultsCount).isEqualTo(10)

        val getComponentResponse = retailerUser.getSDUIFilteredComponents(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(newToYouFilterKey),
            pageNumber = 1L,
            pageSize = 10,
        )
        assertThat(getComponentResponse.paginationData!!.totalResults).isEqualTo(10)
    }

    @Test
    fun `getSDUIFilteredComponents results got recorded`() {
        // Treatment tests in GetLayoutV3ActionFilteredComponentsTest, delete this after treatment ships
        eventSchemaTester.createEventSchemaDynamoTable()
        eventSchemaTester.createEventSchema(
            eventKey = CATEGORIES_PRODUCT_CAT_NAV_EMPTY_STATE_EVENT,
            productArea = "CATEGORIES",
            name = "Category Empty State V2",
            action = EventSchema.Action.ACTION_UNKNOWN,
            parameters = listOf(
                EventSchema.TokenParameter("token1", "label1"),
                EventSchema.TokenParameter("token2", "label2"),
                EventSchema.TokenParameter("token3", "label3"),
            ),
        )

        setUpProducts(20)

        // Has products
        retailerUser.getSDUIFilteredComponents(
            pathIdentity = "women|apparel",
            pageNumber = 1L,
            pageSize = 10L,
        )

        assertThat(eventRecorder.lastRecordedEvent()?.eventKey).isNull()

        with(eventBus.takeEvents<RetailerCatnavEngagementEvent>().single()) {
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(categoryPathIdentifier).isEqualTo("women|apparel")
        }

        // Empty product
        retailerUser.getSDUIFilteredComponents(
            pathIdentity = "home_living|bedding|pillows",
            pageNumber = 1L,
            pageSize = 10L,
        )

        with(eventRecorder.lastRecordedEvent()!!) {
            assertThat(eventKey).isEqualTo(CATEGORIES_PRODUCT_CAT_NAV_EMPTY_STATE_EVENT)
            assertThat(token1).isEqualTo("home_living|bedding|pillows")
            assertThat(token2).isEqualTo("")
            assertThat(token3).isEqualTo("1")
        }

        val catnavEngagementEvent = eventBus.takeEvents<RetailerCatnavEngagementEvent>().single()
        with(catnavEngagementEvent) {
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(categoryPathIdentifier).isEqualTo("home_living|bedding|pillows")
        }
    }

    private fun assertCatNavProductSearchEmptyState(
        component: Component,
        withFilters: Boolean,
        isMobileApp: Boolean,
    ) {
        with(component) {
            // Interactivity

            assertThat(isRequiredForInteractivity).isTrue()
            // logging
            assertThat(loggingData!!.componentInstanceIdentifier).isNull()
            assertThat(loggingData!!.componentType).isEqualTo(SIMPLE_TEXT_BANNER.toString())
            assertThat(loggingData!!.componentName).isEqualTo(CATEGORY_PAGE_EMPTY_FILTERABLE_PRODUCT_GRID)
            assertThat(loggingData!!.requestId).hasSize(25)

            // component
            assertThat(layoutElement).isNull()
            assertThat(headerComponent).isNotNull()

            // title
            val headerTitle = headerComponent!!.title!!
            assertThat(headerTitle.style!!.color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
            assertThat(headerTitle.style!!.decorator).isEqualTo(TextElement.TextDecorator.EMPHASIS)
            if (isMobileApp) {
                assertThat(headerTitle.style!!.type).isEqualTo(TextStyleType.SUBHEADING)
            } else {
                assertThat(headerTitle.style!!.type).isEqualTo(PARAGRAPH)
            }
            assertThat(headerTitle.style!!.textJustification).isEqualTo(TextJustification.CENTER)
            if (withFilters) {
                assertThat(headerTitle.text).isEqualTo("No results match these filters")
            } else {
                assertThat(headerTitle.text).isEqualTo("No results available")
            }

            // subtitle
            val headerSubTitle = headerComponent!!.subTitle!!
            assertThat(headerSubTitle.style!!.color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
            assertThat(headerSubTitle.style!!.type).isEqualTo(PARAGRAPH)
            assertThat(headerSubTitle.style!!.textJustification).isEqualTo(TextJustification.CENTER)
            if (withFilters) {
                assertThat(headerSubTitle.text).isEqualTo("Adjust or clear your filters to see more results.")
                assertThat(headerSubTitle.suffixCTA).isEqualTo("Clear filters")
                assertThat(headerSubTitle.suffixCTAOnClick.single().clearFilter).isEqualTo(ClearFilterAction())
            } else {
                assertThat(headerSubTitle.text).isEqualTo("Try visiting other categories to discover more products.")
                assertThat(headerSubTitle.suffixCTA).isNull()
                assertThat(headerSubTitle.suffixCTAOnClick).isEmpty()
            }

            // style
            assertThat(style!!.bottomSpacing).isEqualTo(Spacing.XXXL)
            assertThat(style!!.topSpacing).isEqualTo(Spacing.XXXL)

            // on view
            assertThat(onView).isEmpty()
        }
    }

    private fun setUpProducts(
        productNumber: Int,
        enableInsiderFreeShipping: Boolean = false,
    ): List<Token<PRODUCT>> {
        // Make them showroom brands.
        testSetupHelper.setBrandAudience(usMidPricePointBrand.token, isElevatedMidPricePointPlus = true)
        testSetupHelper.setBrandAudience(canMidPricePointBrand.token, isElevatedMidPricePointPlus = true)

        val categories = listOf(
            "women",
            "women|apparel",
            "women|apparel|outerwear",
        )
        // Set up MPP+ products
        val womenOutwearProducts = (1..productNumber).map {
            testSetupHelper.createProductForBrand(
                brandToken = canMidPricePointBrand.token,
                taxonomyType = "Bomber Jacket - Women's",
                name = "MPP+ women outwear product",
                categories = categories,
            ).token
        }

        // Products for new products carousel
        for (categoryPathIdentifier in categories) {
            searchServiceClient.overrideProducts(
                categoryPathIdentifier = categoryPathIdentifier,
                results = womenOutwearProducts,
            )
        }

        // Override the created products to Halloween Shop for testing browse page elements
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = "halloween_shop",
            results = womenOutwearProducts,
        )

        // Override the created products to Faire Source Hub for testing browse page elements
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf("category:women|apparel|outerwear"),
            results = womenOutwearProducts,
        )

        // Override the created products for plus size
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = "plus_size|outerwear",
            results = womenOutwearProducts,
        )

        if (enableInsiderFreeShipping) {
            testSetupHelper.addInsiderBenefitsForRetailer(
                retailerToken = retailerUser.token,
                brandToken = usMidPricePointBrand.token,
                freeShippingReason = FreeShippingReason.FAIRE_DIRECT_FREE_SHIPPING,
            )
            testSetupHelper.addInsiderBenefitsForRetailer(
                retailerToken = retailerUser.token,
                brandToken = canMidPricePointBrand.token,
                freeShippingReason = FreeShippingReason.FAIRE_DIRECT_FREE_SHIPPING,
            )
        }
        return womenOutwearProducts
    }
}
