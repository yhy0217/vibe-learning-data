package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.brands.BrandEvent
import com.faire.core.env.Env.Companion.PRODUCTION
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.events.ImpressionTester
import com.faire.events.TestEventRecorder
import com.faire.layout.LayoutSearchSuggestionSettings.BSR_SEARCH_BAR_REFRESH_XP_261126
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_BRAND_METADATA_260831
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AdminUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Component
import com.faire.proto.data.DismissSearchSuggestionRequest
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.SDUIText
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
import com.faire.proto.data.SearchSuggestionPill.PillVariant
import com.faire.proto.data.SearchSuggestionsComponent.SearchSuggestionVariant
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETEROGENEOUS_RANKING_261116
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import com.faire.proto.data.SearchSuggestionPill.DismissSearchSuggestionRequest as DismissSearchSuggestionPillRequest

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class GetLayoutV3SearchSuggestionsEmptyPageActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var eventRecorder: TestEventRecorder

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand1: BrandEvent
    private lateinit var brand2: BrandEvent

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        brand1 = testSetupHelper.createBrand(name = "Ceramic House")
        brand2 = testSetupHelper.createBrand()
        settingsMutator.writeSingleValue(SEARCH_SUGGESTIONS_BRAND_METADATA_260831, false)
        // Pin to control so the responsivePillsConfig assertions below check the legacy cap, not
        // whichever value TYPEAHEAD_HETEROGENEOUS_RANKING_261116's defaultTestValue happens to be.
        settingsMutator.writeSingleValue(TYPEAHEAD_HETEROGENEOUS_RANKING_261116, false)
    }

    @Test
    fun `get empty page suggestions recently view brands listed by last visited timestamp`() {
        // Explicitly test in web browser mode since we're testing desktop components
        actionScopedRequestInformationProvider.asWebBrowser {
            val emptyResponse = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
            assertThat(emptyResponse.viewLayout!!.content.single().layoutSection!!.components).isEmpty()

            visitBrands()

            val response = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)

            // Verify section is required for interactivity
            val section = response.viewLayout!!.content.single()
            assertThat(section.isRequiredForInteractivity).isTrue()

            // Verify all components are required for interactivity
            val components = section.layoutSection!!.components
            for (component in components) {
                assertThat(component.isRequiredForInteractivity).describedAs("Component ${component.loggingData?.componentName} should be required for interactivity").isTrue()
            }

            // Get the desktop component which should be the second one since mobile is first
            val recentlyVisitedBrandsComponent = components[1]
            with(recentlyVisitedBrandsComponent.searchSuggestionsComponent!!) {
                assertThat(title!!.slateTextSegments.single().content).isEqualTo("Recently viewed brands")
                assertThat(pills).hasSize(2)
                assertThat(pills).allSatisfy { assertThat(it.variant).isEqualTo(PillVariant.RECENT_BRAND) }
                val firstPill = pills.first()
                assertThat(firstPill.image!!.image!!.url).isEqualTo(brand2.profileImage!!.url)
                assertThat(firstPill.text!!.slateTextSegments.single().content).isEqualTo(brand2.name)
                assertThat(firstPill.actions.single().navigate!!.link).isEqualTo("/brand/${brand2.token}?refType=SUGGESTIONS_RECENT_BRANDS")
                assertThat(firstPill.dismissRequest?.dismissBrand?.brandToken).isEqualTo(brand2.token.id)
                val lastPill = pills.last()
                assertThat(lastPill.image!!.image!!.url).isEqualTo(brand1.profileImage!!.url)
                assertThat(lastPill.text!!.slateTextSegments.single().content).isEqualTo(brand1.name)
                assertThat(lastPill.actions.single().navigate!!.link).isEqualTo("/brand/${brand1.token}?refType=SUGGESTIONS_RECENT_BRANDS")
                assertThat(lastPill.dismissRequest?.dismissBrand?.brandToken).isEqualTo(brand1.token.id)
                val pillsConfig = responsivePillsConfig!!
                assertThat(pillsConfig.mobileAndAbove).isEqualTo(4)
                assertThat(pillsConfig.tabletAndAbove).isEqualTo(7)
                assertThat(pillsConfig.desktopAndAbove).isEqualTo(10)
                assertThat(pillsConfig.xLargeAndAbove).isEqualTo(10)
            }

            val suggestionEvents = eventRecorder.allRecordedEvents()
                .filter { it.normalizedPath.startsWith("/suggestions/") }
            assertThat(suggestionEvents).hasSize(2)
            assertThat(suggestionEvents[0].normalizedPath)
                .isEqualTo("/suggestions/query//total/0/brands/0/searches/0/trending/0")
            assertThat(suggestionEvents[1].normalizedPath)
                .isEqualTo("/suggestions/query//total/2/brands/2/searches/0/trending/0")
        }
    }

    @Test
    fun `dismiss recent brand visit suggestion`() {
        visitBrands()

        // Explicitly test in web browser mode since we're testing desktop components
        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)

            // Get the desktop component which should be the second one since mobile is first
            val recentBrandsComponent = response.viewLayout!!.content.single().layoutSection!!.components[1]
            val pills = recentBrandsComponent.searchSuggestionsComponent!!.pills
            assertThat(pills).hasSize(2)

            val dismissRequest = recentBrandsComponent.searchSuggestionsComponent!!.pills.first().dismissRequest!!
            retailerUser.dismissSearchSuggestions(dismissRequest.toTopLevel())

            val updatedResponse = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
            // Get the desktop component again to check the updated pills
            val updatedRecentBrandsComponent = updatedResponse.viewLayout!!.content.single().layoutSection!!.components[1]
            assertThat(
                updatedRecentBrandsComponent.searchSuggestionsComponent!!.pills,
            ).hasSize(1)
        }
    }

    @Test
    fun `get empty page suggestions recent search queries`() {
        searchServiceClient.overrideRecentSearchTerms(listOf("one", "two"))

        // Explicitly test in web browser mode to verify "Recent searches" title
        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
            // Get the desktop component which should be the second one since mobile is first
            val recentSearchComponent = response.viewLayout!!.content.single().layoutSection!!.components[1]
            with(recentSearchComponent.searchSuggestionsComponent!!) {
                assertThat(title!!.slateTextSegments.single().content).isEqualTo("Recent searches")
                assertThat(pills).hasSize(2)
                assertThat(pills).allSatisfy { assertThat(it.variant).isEqualTo(PillVariant.RECENT_SEARCH) }
                assertThat(pills).allSatisfy { assertThat(it.image).isNull() }
                val firstPill = pills.first()
                assertThat(firstPill.text!!.slateTextSegments.single().content).isEqualTo("one")
                assertThat(firstPill.actions.single().navigate!!.link).isEqualTo("/search?q=one&refType=SUGGESTIONS_RECENT_SEARCHES")
                assertThat(firstPill.dismissRequest?.dismissSearch?.query).isEqualTo("one")
                assertThat(firstPill.eventId).isEqualTo("one")
                val lastPill = pills.last()
                assertThat(lastPill.text!!.slateTextSegments.single().content).isEqualTo("two")
                assertThat(lastPill.actions.single().navigate!!.link).isEqualTo("/search?q=two&refType=SUGGESTIONS_RECENT_SEARCHES")
                assertThat(lastPill.dismissRequest?.dismissSearch?.query).isEqualTo("two")
                assertThat(lastPill.eventId).isEqualTo("two")
                val pillsConfig = responsivePillsConfig!!
                assertThat(pillsConfig.mobileAndAbove).isEqualTo(4)
                assertThat(pillsConfig.tabletAndAbove).isEqualTo(7)
                assertThat(pillsConfig.desktopAndAbove).isEqualTo(10)
                assertThat(pillsConfig.xLargeAndAbove).isEqualTo(10)
            }
        }
    }

    @Test
    fun `dismiss recent search queries`() {
        searchServiceClient.overrideRecentSearchTerms(listOf("one"))

        // Explicitly test in web browser mode since we're testing desktop components
        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)

            // Get the desktop component which should be the second one since mobile is first
            val recentSearchComponent = response.viewLayout!!.content.single().layoutSection!!.components[1]
            val dismissRequest = recentSearchComponent.searchSuggestionsComponent!!.pills.single().dismissRequest!!

            retailerUser.dismissSearchSuggestions(dismissRequest.toTopLevel())

            val updatedResponse = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
            // After dismissing the only search query, all components should be removed since there are no recent searches
            assertThat(updatedResponse.viewLayout!!.content.single().layoutSection!!.components).isEmpty()
        }
    }

    @Test
    fun `dismiss recent brand visit via DELETE suggestions endpoint`() {
        visitBrands()

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
            val recentBrandsComponent = response.viewLayout!!.content.single().layoutSection!!.components[1]
            val pills = recentBrandsComponent.searchSuggestionsComponent!!.pills
            assertThat(pills).hasSize(2)

            val pillDismissRequest = pills.first().dismissRequest!!
            retailerUser.dismissSearchSuggestionsItem(
                DismissSearchSuggestionRequest(
                    dismissBrand = DismissSearchSuggestionRequest.DismissRecentBrand(
                        brandToken = pillDismissRequest.dismissBrand!!.brandToken,
                    ),
                ),
            )

            val updatedResponse = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
            assertThat(
                updatedResponse.viewLayout!!.content.single().layoutSection!!.components[1]
                    .searchSuggestionsComponent!!.pills,
            ).hasSize(1)
        }
    }

    @Test
    fun `dismiss recent search query via DELETE suggestions endpoint`() {
        searchServiceClient.overrideRecentSearchTerms(listOf("one"))

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
            val recentSearchComponent = response.viewLayout!!.content.single().layoutSection!!.components[1]
            val pillDismissRequest = recentSearchComponent.searchSuggestionsComponent!!.pills.single().dismissRequest!!

            retailerUser.dismissSearchSuggestionsItem(
                DismissSearchSuggestionRequest(
                    dismissSearch = DismissSearchSuggestionRequest.DismissRecentSearch(
                        query = pillDismissRequest.dismissSearch!!.query,
                    ),
                ),
            )

            val updatedResponse = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
            assertThat(updatedResponse.viewLayout!!.content.single().layoutSection!!.components).isEmpty()
        }
    }

    @Test
    fun `recent suggestions capped to 10 items`() {
        searchServiceClient.overrideRecentSearchTerms((1..11).map { "query$it" })
        visitUniqueBrands(11)

        // Web
        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
            // Get the desktop components which should be the second and third ones since mobile is first
            val recentQueries = response.viewLayout!!.content.single().layoutSection!!.components[1]
            with(recentQueries.searchSuggestionsComponent!!) {
                assertThat(title!!.slateTextSegments.single().content).isEqualTo("Recent searches")
                assertThat(pills).hasSize(10)
                // Should use FLOW_ROW variant on desktop
                assertThat(variant).isEqualTo(SearchSuggestionVariant.FLOW_ROW)
            }
            val recentBrands = response.viewLayout!!.content.single().layoutSection!!.components[2]
            with(recentBrands.searchSuggestionsComponent!!) {
                assertThat(title!!.slateTextSegments.single().content).isEqualTo("Recently viewed brands")
                assertThat(pills).hasSize(10)
                // Should use FLOW_ROW variant on desktop
                assertThat(variant).isEqualTo(SearchSuggestionVariant.FLOW_ROW)
            }

            val responsiveConfigs = response.viewLayout!!.content.single().layoutSection!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!

            // Mobile and tablet show only mobile component at full width
            assertThat(responsiveConfigs.mobileAndAbove.map { it.componentWidth }).containsExactly(100f)
            assertThat(responsiveConfigs.tabletAndAbove.map { it.componentWidth }).containsExactly(100f)

            // Desktop and xlarge show recent searches and brands at full width
            assertThat(responsiveConfigs.desktopAndAbove.map { it.componentWidth }).containsExactly(100f, 100f)
            assertThat(responsiveConfigs.xLargeAndAbove.map { it.componentWidth }).containsExactly(100f, 100f)
        }

        // mApp
        actionScopedRequestInformationProvider.asMobileClient {
            val appResponse = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
            // Get the mobile component which combines recent searches and brands
            val appRecentComponent = appResponse.viewLayout!!.content.single().layoutSection!!.components[0]
            with(appRecentComponent.searchSuggestionsComponent!!) {
                assertThat(title!!.slateTextSegments.single().content).isEqualTo("Recent")
                // Mobile shows max 5 items (3 recent searches + 2 recent brands)
                assertThat(pills).hasSize(5)
                // First 3 items should be recent searches
                assertThat(pills.take(3)).allSatisfy { assertThat(it.variant).isEqualTo(PillVariant.RECENT_SEARCH) }
                // Last 2 items should be recent brands
                assertThat(pills.drop(3)).allSatisfy { assertThat(it.variant).isEqualTo(PillVariant.RECENT_BRAND) }
            }
        }
    }

    @Test
    fun `mobile recent items combines searches and brands`() {
        // Setup some recent searches and brand visits
        searchServiceClient.overrideRecentSearchTerms(listOf("search1", "search2", "search3", "search4"))
        visitUniqueBrands(4)

        actionScopedRequestInformationProvider.asMobileClient {
            val response = retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
            val allComponents = response.viewLayout!!.content.single().layoutSection!!.components

            // Filter components that are visible on mobile
            val mobileComponents = allComponents.filter { component ->
                component.viewports.contains(WebClientSize.MOBILE)
            }

            // Should have only one component that combines both searches and brands
            assertThat(mobileComponents).hasSize(1)

            with(mobileComponents[0].searchSuggestionsComponent!!) {
                // Title should be "Recent" on mobile
                assertThat(title!!.slateTextSegments.single().content).isEqualTo("Recent")
                // Should use COLUMN variant on mobile
                assertThat(variant).isEqualTo(SearchSuggestionVariant.COLUMN)

                // Should have max 5 items total
                assertThat(pills).hasSize(5)

                // First 3 should be recent searches
                assertThat(pills.take(3)).allSatisfy { pill ->
                    assertThat(pill.variant).isEqualTo(PillVariant.RECENT_SEARCH)
                    assertThat(pill.image).isNull()
                }
                assertThat(pills.take(3).map { it.text!!.slateTextSegments.single().content })
                    .containsExactly("search1", "search2", "search3")

                // Last 2 should be recent brands (most recent first)
                assertThat(pills.drop(3)).hasSize(2)
                assertThat(pills.drop(3)).allSatisfy { pill ->
                    assertThat(pill.variant).isEqualTo(PillVariant.RECENT_BRAND)
                    assertThat(pill.image).isNotNull()
                }

                // Verify responsive config is correct for mobile
                val pillsConfig = responsivePillsConfig!!
                assertThat(pillsConfig.mobileAndAbove).isEqualTo(5)
                assertThat(pillsConfig.tabletAndAbove).isEqualTo(5)
            }

            // Verify component has correct viewports
            assertThat(mobileComponents[0].viewports).containsExactly(
                WebClientSize.MOBILE,
                WebClientSize.TABLET,
            )
        }
    }

    @Test
    fun `impersonated users cannot delete retailer suggestion in non-test environments`() {
        val adminUserTester = adminUserTesterFactory.create()
        val impersonatedUserTester = retailerUserTesterFactory.createImpersonated(
            adminUserTester,
            retailerUser,
        )

        visitBrands()

        // Explicitly test in web browser mode since we're testing desktop components
        actionScopedRequestInformationProvider.asWebBrowser {
            val response = impersonatedUserTester.getSearchSuggestionsEmptyPage(retailerUser.token)

            // Get the desktop component which should be the second one since mobile is first
            val recentBrandsComponent = response.viewLayout!!.content.single().layoutSection!!.components[1]
            val pills = recentBrandsComponent.searchSuggestionsComponent!!.pills
            assertThat(pills).hasSize(2)

            val dismissRequest = recentBrandsComponent.searchSuggestionsComponent!!.pills.first().dismissRequest!!

            assertThatThrownBy {
                env.of(PRODUCTION) {
                    impersonatedUserTester.dismissSearchSuggestions(dismissRequest.toTopLevel())
                }
            }.isBadRequest()

            impersonatedUserTester.dismissSearchSuggestions(dismissRequest.toTopLevel())

            val updatedResponse = impersonatedUserTester.getSearchSuggestionsEmptyPage(retailerUser.token)
            assertThat(
                updatedResponse.viewLayout!!.content.single().layoutSection!!.components[1]
                    .searchSuggestionsComponent!!.pills,
            ).hasSize(1)
        }
    }

    @Test
    fun `empty page suggestions rejects retailer token that does not match session`() {
        val otherRetailerUser = retailerUserTesterFactory.create()

        assertThatThrownBy {
            retailerUser.getSearchSuggestionsEmptyPage(otherRetailerUser.token)
        }.isForbidden()
    }

    @Test
    fun `search recommendations`() {
        searchServiceClient.overrideSearchRecommendations(listOf("one", "two", "three"))
        val response = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
        }
        assertThat(response.recommendedQueries.map { it.name }).containsExactly(
            "one",
            "two",
            "three",
        )
        assertThat(response.suggestedNaturalLanguageSearchQueries).isEmpty()
    }

    @Test
    fun `natural langauge suggestions`() {
        searchServiceClient.overrideNaturalLanguageQuerySuggestions(
            listOf("one", "two", "three"),
        )
        val response = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
        }
        assertThat(response.recommendedQueries).isEmpty()
        assertThat(response.suggestedNaturalLanguageSearchQueries).containsExactly(
            "one",
            "two",
            "three",
        )
    }

    @Test
    fun `trending searches`() {
        searchServiceClient.overrideSearchRecommendations(listOf("one", "two", "three"))
        val response = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchSuggestionsEmptyPage(retailerUser.token)
        }
        val component = response.viewLayout!!.content.single().layoutSection!!.components
        assertThat(component).hasSize(2)
        assertTrendingSearchesComponent(component.first { it.viewports.contains(WebClientSize.MOBILE) })
        assertTrendingSearchesComponent(component.first { it.viewports.contains(WebClientSize.DESKTOP) })
    }

    @Test
    fun `typeahead suggestions returns empty state suggestions for empty query`() {
        searchServiceClient.overrideRecentSearchTerms(listOf("blue vases", "ceramic pots"))

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestions("")

            assertThat(response.requestId).isNotNull()
            val component = response.viewLayout!!.content.single().layoutSection!!.components.single()

            assertThat(component.loggingData?.componentName).isEqualTo("empty_state_suggestions")
            assertThat(component.isRequiredForInteractivity).isTrue()

            with(component.searchSuggestionsComponent!!) {
                assertThat(variant).isEqualTo(SearchSuggestionVariant.COLUMN)
                assertThat(items).hasSize(2)
                assertThat(items.map { it.text!!.slateTextSegments.single().content })
                    .containsExactly("blue vases", "ceramic pots")
                assertThat(items.map { it.actions.single().navigate!!.link }).containsExactly(
                    "/search?q=blue%20vases&refType=SUGGESTIONS_RECENT_SEARCHES",
                    "/search?q=ceramic%20pots&refType=SUGGESTIONS_RECENT_SEARCHES",
                )
                val pillsConfig = responsivePillsConfig!!
                assertThat(pillsConfig.desktopAndAbove).isEqualTo(15)
                assertThat(pillsConfig.xLargeAndAbove).isEqualTo(15)
            }
        }
    }

    @Test
    fun `typeahead suggestions returns null viewLayout when no data for empty query and no trending`() {
        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestions("")

            assertThat(response.requestId).isNotNull()
            assertThat(response.viewLayout).isNull()

            // Event is still logged for empty empty-state results
            val recordedEvent = eventRecorder.lastRecordedEvent()
            assertThat(recordedEvent).isNotNull()
            assertThat(recordedEvent!!.normalizedPath)
                .isEqualTo("/suggestions/query//total/0/brands/0/searches/0/trending/0")
            val suggestionImpressions = impressionTester.getSuggestionImpressions()
            assertThat(suggestionImpressions).isEmpty()
        }
    }

    @Test
    fun `typeahead suggestions returns null viewLayout for new retailers with no history`() {
        searchServiceClient.overrideSearchRecommendations(listOf("coffee machines", "candle", "makeup bag"))

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestions("")

            assertThat(response.requestId).isNotNull()
            assertThat(response.viewLayout).isNull()

            // Event is still logged for empty empty-state results
            val recordedEvent = eventRecorder.lastRecordedEvent()
            assertThat(recordedEvent).isNotNull()
            assertThat(recordedEvent!!.normalizedPath)
                .isEqualTo("/suggestions/query//total/0/brands/0/searches/0/trending/0")
            val suggestionImpressions = impressionTester.getSuggestionImpressions()
            assertThat(suggestionImpressions).isEmpty()
        }
    }

    @Test
    fun `typeahead suggestions returns fallback query suggestion when no matches found`() {
        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestions("zzzznonexistent")

            assertThat(response.requestId).isNotNull()
            assertThat(response.viewLayout).isNotNull()

            val components = response.viewLayout!!.content.single().layoutSection!!.components
            assertThat(components).hasSize(1)
            with(components.single().searchSuggestionsComponent!!) {
                assertThat(items).hasSize(1)
                val fallbackItem = items.single()
                assertThat(fallbackItem.variant).isEqualTo(ItemVariant.SUGGESTED_SEARCH)
                assertThat(fallbackItem.eventId).isEqualTo("zzzznonexistent")
            }

            // Impression logging records the fallback suggestion
            val recordedEvent = eventRecorder.lastRecordedEvent()
            assertThat(recordedEvent).isNotNull()
            assertThat(recordedEvent!!.normalizedPath)
                .isEqualTo("/suggestions/query/zzzznonexistent/total/1/brands/0/searches/1/trending/0")
            val suggestionImpressions = impressionTester.getSuggestionImpressions()
            assertThat(suggestionImpressions).hasSize(1)
        }
    }

    @Test
    fun `recommended queries endpoint returns search recommendations`() {
        searchServiceClient.overrideSearchRecommendations(listOf("one", "two", "three"))

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchRecommendedQueries()

            assertThat(response.recommendedQueries).containsExactly("one", "two", "three")
        }
    }

    @Test
    fun `typeahead empty state shows only recent items regardless of history count`() {
        searchServiceClient.overrideRecentSearchTerms(listOf("blue vases", "ceramic pots", "wooden shelves"))
        searchServiceClient.overrideSearchRecommendations(listOf("coffee machines", "candle"))

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestions("")

            val components = response.viewLayout!!.content.single().layoutSection!!.components
            assertThat(components).hasSize(1)

            with(components.single().searchSuggestionsComponent!!) {
                assertThat(title!!.slateTextSegments.single().content).isEqualTo("Recent")
                assertThat(items.map { it.text!!.slateTextSegments.single().content })
                    .containsExactly("blue vases", "ceramic pots", "wooden shelves")
                assertThat(items).allSatisfy { item ->
                    assertThat(item.actions.single().navigate!!.link)
                        .contains("refType=SUGGESTIONS_RECENT_SEARCHES")
                }
            }

            val responsiveConfigs = response.viewLayout!!.content.single().layoutSection!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
            assertThat(responsiveConfigs.mobileAndAbove.map { it.componentWidth }).containsExactly(100f)
            assertThat(responsiveConfigs.desktopAndAbove.map { it.componentWidth }).containsExactly(100f)

            val suggestionEvents = eventRecorder.allRecordedEvents()
                .filter { it.normalizedPath.startsWith("/suggestions/") }
            assertThat(suggestionEvents).hasSize(1)
            assertThat(suggestionEvents.single().normalizedPath)
                .isEqualTo("/suggestions/query//total/3/brands/0/searches/3/trending/0")
        }
    }

    @Test
    fun `typeahead suggestions returns response with request id for query`() {
        searchServiceClient.overrideRecentSearchTerms(listOf("blue vases", "ceramic pots"))

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestions("cer")

            assertThat(response.requestId).isNotNull()
            val component = response.viewLayout!!.content.single().layoutSection!!.components.single()

            // Should include the matching recent search
            with(component.searchSuggestionsComponent!!) {
                assertThat(items).isNotEmpty()
                val matchingItem = items.first { it.text!!.fullText() == "ceramic pots" }
                assertThat(matchingItem.actions.single().navigate!!.link)
                    .isEqualTo("/search?q=ceramic%20pots&refType=SUGGESTIONS_RECENT_SEARCHES")
            }

            // Verify event was recorded
            val recordedEvent = eventRecorder.lastRecordedEvent()
            assertThat(recordedEvent).isNotNull()
            assertThat(recordedEvent!!.normalizedPath).isEqualTo("/suggestions/query/cer/total/1/brands/0/searches/1/trending/0")

            // Verify suggestion impressions were recorded
            val suggestionImpressions = impressionTester.getSuggestionImpressions()
            assertThat(suggestionImpressions).isNotEmpty()
            assertThat(suggestionImpressions).allSatisfy { impression ->
                assertThat(impression.retailerToken).isEqualTo(retailerUser.token.id)
                assertThat(impression.requestId).isEqualTo(response.requestId)
            }
        }
    }

    @Test
    fun `typeahead suggestions returns suggestions with component structure`() {
        searchServiceClient.overrideRecentSearchTerms(listOf("blue vases", "ceramic pots"))

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestions("cer")

            val section = response.viewLayout!!.content.single()
            assertThat(section.isRequiredForInteractivity).isTrue()

            val components = section.layoutSection!!.components
            assertThat(components).hasSize(1)

            val component = components.single()
            assertThat(component.loggingData?.componentName).isEqualTo("typeahead_suggestions")
            assertThat(component.isRequiredForInteractivity).isTrue()
            assertThat(component.searchSuggestionsComponent).isNotNull()
            assertThat(component.searchSuggestionsComponent!!.items).isNotEmpty()
        }
    }

    @Test
    fun `typeahead suggestions mobile returns column variant`() {
        searchServiceClient.overrideRecentSearchTerms(listOf("pottery bowls", "ceramic plates"))

        actionScopedRequestInformationProvider.asMobileClient {
            val response = retailerUser.getSearchSuggestions("pot")

            val component = response.viewLayout!!.content.single().layoutSection!!.components.single()

            assertThat(component.loggingData?.componentName).isEqualTo("typeahead_suggestions")
            with(component.searchSuggestionsComponent!!) {
                assertThat(variant).isEqualTo(SearchSuggestionVariant.COLUMN)
                assertThat(items).isNotEmpty()
                val matchingItem = items.first { it.text!!.fullText() == "pottery bowls" }
                assertThat(matchingItem.actions.single().navigate!!.link)
                    .isEqualTo("/search?q=pottery%20bowls&refType=SUGGESTIONS_RECENT_SEARCHES")
                val pillsConfig = responsivePillsConfig!!
                assertThat(pillsConfig.mobileAndAbove).isEqualTo(13)
                assertThat(pillsConfig.tabletAndAbove).isEqualTo(13)
            }
        }
    }

    @Test
    fun `typeahead suggestions desktop returns column variant`() {
        searchServiceClient.overrideRecentSearchTerms(listOf("pottery bowls", "ceramic plates"))

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestions("pot")

            val component = response.viewLayout!!.content.single().layoutSection!!.components.single()

            assertThat(component.loggingData?.componentName).isEqualTo("typeahead_suggestions")
            with(component.searchSuggestionsComponent!!) {
                assertThat(variant).isEqualTo(SearchSuggestionVariant.COLUMN)
                assertThat(items).isNotEmpty()
                val matchingItem = items.first { it.text!!.fullText() == "pottery bowls" }
                assertThat(matchingItem.actions.single().navigate!!.link)
                    .isEqualTo("/search?q=pottery%20bowls&refType=SUGGESTIONS_RECENT_SEARCHES")
                val pillsConfig = responsivePillsConfig!!
                assertThat(pillsConfig.desktopAndAbove).isEqualTo(15)
                assertThat(pillsConfig.xLargeAndAbove).isEqualTo(15)
            }
        }
    }

    @Test
    fun `typeahead suggestions populate items, not pills`() {
        searchServiceClient.overrideRecentSearchTerms(listOf("pottery bowls", "ceramic plates"))

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestions("pot")

            val component = response.viewLayout!!.content.single().layoutSection!!.components.single()
            val suggestionsComponent = component.searchSuggestionsComponent!!
            assertThat(suggestionsComponent.items).isNotEmpty()
            assertThat(suggestionsComponent.pills).isEmpty()
        }
    }

    @Test
    fun `typeahead suggestions has zero component padding - section handles padding`() {
        settingsMutator.writeSingleValue(BSR_SEARCH_BAR_REFRESH_XP_261126, false)
        searchServiceClient.overrideRecentSearchTerms(listOf("pottery bowls", "ceramic plates"))

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestions("pot")

            val component = response.viewLayout!!.content.single().layoutSection!!.components.single()
            assertThat(component.style?.topSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(component.style?.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)

            val sectionStyle = response.viewLayout!!.content.single().style
            assertThat(sectionStyle?.responsiveTopPadding?.mobileAndAbove).isEqualTo(Spacing.S)
            assertThat(sectionStyle?.responsiveTopPadding?.tabletAndAbove).isEqualTo(Spacing.R)
        }
    }

    @Test
    fun `typeahead query suggestions exclude items already in recent searches`() {
        // Set up recent searches and query suggestions with some overlap
        // Recent searches are prefix-filtered, so for query "blue", only "blue vases" and "blue mugs" match
        searchServiceClient.overrideRecentSearchTerms(listOf("blue vases", "blue mugs"))
        // Query suggestions include some items that overlap with matching recent searches
        searchServiceClient.overrideQuerySuggestions(
            "blue",
            listOf("blue vases", "blue candles", "blue mugs", "blue plates"),
        )

        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getSearchSuggestions("blue")

            val component = response.viewLayout!!.content.single().layoutSection!!.components.single()
            val items = component.searchSuggestionsComponent!!.items

            // Recent searches should appear first (prefix-matched: "blue vases", "blue mugs")
            val recentSearchItems = items.filter { it.variant == ItemVariant.RECENT_SEARCH }
            assertThat(recentSearchItems.map { it.text!!.fullText() })
                .containsExactly("blue vases", "blue mugs")

            // Query suggestions should NOT include items already shown in recent searches
            val querySuggestionItems = items.filter { it.variant == ItemVariant.SUGGESTED_SEARCH }
            assertThat(querySuggestionItems.map { it.text!!.fullText() })
                .containsExactly("blue candles", "blue plates")

            // Verify suggestion impressions were recorded with correct types
            val suggestionImpressions = impressionTester.getSuggestionImpressions()
            assertThat(suggestionImpressions).hasSize(4)
            val recentImpressions = suggestionImpressions.filter {
                it.suggestionType == SearchRequestReferrerType.SUGGESTIONS_RECENT_SEARCHES
            }
            val queryImpressions = suggestionImpressions.filter {
                it.suggestionType == SearchRequestReferrerType.SUGGESTIONS_SEARCH_QUERIES
            }
            assertThat(recentImpressions.map { it.query }).containsExactly("blue vases", "blue mugs")
            assertThat(queryImpressions.map { it.query }).containsExactly("blue candles", "blue plates")
        }
    }

    private fun assertTrendingSearchesComponent(
        component: Component,
    ) {
        assertThat(component.loggingData?.componentName).isEqualTo("trending_searches")

        val suggestionsComponent = component.searchSuggestionsComponent!!
        assertThat(suggestionsComponent.title?.slateTextSegments?.single()?.content).isEqualTo("Trending searches")

        val pills = suggestionsComponent.pills
        assertThat(pills).hasSize(3)
        assertThat(pills.map { it.text!!.slateTextSegments.single().content }).containsExactly(
            "one",
            "two",
            "three",
        )
        assertThat(pills).allSatisfy { assertThat(it.variant).isEqualTo(PillVariant.TRENDING_SEARCH) }
        assertThat(pills.map { it.actions.single().navigate!!.link }).containsExactly(
            "/search?q=one&refType=SUGGESTIONS_TRENDING_SEARCHES",
            "/search?q=two&refType=SUGGESTIONS_TRENDING_SEARCHES",
            "/search?q=three&refType=SUGGESTIONS_TRENDING_SEARCHES",
        )
        assertThat(pills.map { it.eventId }).containsExactly("one", "two", "three")
        if (component.viewports.contains(WebClientSize.MOBILE)) {
            // Mobile variant
            assertThat(suggestionsComponent.variant).isEqualTo(SearchSuggestionVariant.COLUMN)
            assertThat(component.viewports).containsExactly(
                WebClientSize.MOBILE,
                WebClientSize.TABLET,
            )
            assertThat(suggestionsComponent.responsivePillsConfig).isEqualTo(
                ResponsiveInt(
                    mobileAndAbove = 4,
                    tabletAndAbove = 7,
                ),
            )
        } else {
            // Desktop variant
            assertThat(component.searchSuggestionsComponent!!.variant).isEqualTo(SearchSuggestionVariant.FLOW_ROW)
            assertThat(component.viewports).containsExactly(
                WebClientSize.DESKTOP,
                WebClientSize.XLARGE_DESKTOP,
            )
            assertThat(component.searchSuggestionsComponent!!.responsivePillsConfig).isEqualTo(
                ResponsiveInt(
                    desktopAndAbove = 10,
                    xLargeAndAbove = 10,
                ),
            )
        }
    }

    private fun visitBrands() {
        testSetupHelper.createRetailerBrandVisit(retailerUser.token, brand1.token)
        clock.advance(1, TimeUnit.MINUTES)
        testSetupHelper.createRetailerBrandVisit(retailerUser.token, brand2.token)
    }

    private fun visitUniqueBrands(num: Int) {
        repeat(num) {
            val brand = testSetupHelper.createBrand()
            testSetupHelper.createRetailerBrandVisit(retailerUser.token, brand.token)
            clock.advance(1, TimeUnit.MINUTES)
        }
    }
}

private fun SDUIText.fullText(): String =
    slateTextSegments.joinToString("") { it.content.orEmpty() }

// TODO(Fides): Remove once empty state producers populate .items
private fun DismissSearchSuggestionPillRequest.toTopLevel(): DismissSearchSuggestionRequest {
    return DismissSearchSuggestionRequest(
        dismissSearch = dismissSearch?.let { DismissSearchSuggestionRequest.DismissRecentSearch(query = it.query) },
        dismissBrand = dismissBrand?.let { DismissSearchSuggestionRequest.DismissRecentBrand(brandToken = it.brandToken) },
    )
}
