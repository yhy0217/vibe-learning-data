package com.faire.layout.brand_page

import com.faire.brands.BrandEvent
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.time.today
import com.faire.layout.LayoutBrandPageSettings.IMMERSIVE_BRAND_TILE_BYML_XP_261124
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.BrandPageLayoutResponse
import com.faire.search.TestSearchServiceClient
import com.faire.search.brands.BrandExclusionRule
import com.faire.search.brands.createRulesForRetailer
import com.faire.search.brands.incrementality.BrandIncrementalityExclusionRule
import com.faire.search.brands.incrementality.BrandIncrementalityTestHelper
import com.faire.search.brands.removeExcludedLayoutBrandsAndReturnExclusions
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone.UTC
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val SWITCH_BACK_DATE_DEFAULT_VALUE = DateTime(2023, 1, 1, 0, 0, 0, UTC)

/**
 * Brand incrementality exclusion for the brand-page "brands you may like" carousel now happens inside the search
 * service: it down-ranks (moves to the end of the ranked results) rather than removes hidden brands before
 * returning them via [SearchRecommendedBrandsClient]. See `RecommendedBrandsSideEffectTest` in the
 * `search` module for coverage of that ranking and hidden-result logging behavior (FD-349187).
 *
 * The fake [TestSearchServiceClient] used here has no ranking logic of its own, so this test drives the real
 * [BrandIncrementalityExclusionRule] directly to determine which brands brand incrementality currently hides for
 * the retailer (same experiment-assignment + switchback + hidden-brand configuration the search service consults),
 * simulates the resulting down-ranked order, and asserts the carousel on the brand page relays it end to end.
 */
@TagProductArea(ProductArea.BRAND_INCREMENTALITY)
@MiskTest(startService = true)
internal class BrandPageBrandIncrementalityExclusionRuleTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var brandIncrementalityTestHelper: BrandIncrementalityTestHelper

    @Inject
    private lateinit var brandIncrementalityExclusionRuleFactory: BrandIncrementalityExclusionRule.Factory

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(IMMERSIVE_BRAND_TILE_BYML_XP_261124, false)
        /**
         * Due to the switch-back logic, we only exclude brands for retailers in the treatment group of some XP when the
         * difference of days between today and the reference date is odd.
         * However, we only consider it to be the next day after 6AM UTC, so we need to set the current date to one day
         * after the reference date and the current hour of day to some hour >= the switchback hour to hide the brands
         * for retailers in the treatment groups. This makes the tests a little easier to understand.
         */
        val switchbackHour = brandIncrementalityTestHelper.getSwitchbackHour()
        clock.setNow(
            SWITCH_BACK_DATE_DEFAULT_VALUE.plusDays(1).withHourOfDay(switchbackHour),
        )

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brands hidden by brand incrementality are downranked in similar brands carousel`() {
        val retailerUser = retailerUserTesterFactory.create()
        val targetBrand = testSetupHelper.createBrand()

        val enterpriseBrand = testSetupHelper.createBrand()
        val establishedBrand = testSetupHelper.createBrand()
        val longTailBrand = testSetupHelper.createBrand()
        val otherBrands = (0..8).map { testSetupHelper.createBrand() }
        val similarBrands = listOf(enterpriseBrand, establishedBrand, longTailBrand) + otherBrands

        brandIncrementalityTestHelper.setExperimentAssignments(enterprise = false, established = false, longTail = false)
        brandIncrementalityTestHelper.configureHiddenBrands {
            enterprise {
                date { clock.today() }
                brandTokens { listOf(enterpriseBrand.token) }
            }
            established {
                date { clock.today() }
                brandTokens { listOf(establishedBrand.token) }
            }
            longTail {
                date { clock.today() }
                brandTokens { listOf(longTailBrand.token) }
            }
        }

        // Not in treatment: brand incrementality hides nothing, so the carousel shows the natural order.
        assertThat(searchAndGetCarouselBrandTokens(retailerUser, targetBrand, similarBrands))
            .isEqualTo(similarBrands.map { it.token.id })

        // In treatment: brand incrementality hides the three test brands. The search service down-ranks (rather
        // than removes) them, so they still appear in the carousel, just moved to the end.
        brandIncrementalityTestHelper.setExperimentAssignments(enterprise = true, established = true, longTail = true)

        assertThat(searchAndGetCarouselBrandTokens(retailerUser, targetBrand, similarBrands))
            .isEqualTo(otherBrands.map { it.token.id } + listOf(enterpriseBrand, establishedBrand, longTailBrand).map { it.token.id })
    }

    /**
     * Feeds [similarBrands] to the fake [TestSearchServiceClient], down-ranked as the search service currently
     * would (per [simulateDownrankedOrder]), and returns the brand tokens the brand page's carousel renders.
     */
    private fun searchAndGetCarouselBrandTokens(
        retailerUser: RetailerUserTester,
        targetBrand: BrandEvent,
        similarBrands: List<BrandEvent>,
    ): List<String?> {
        val downrankedOrder = simulateDownrankedOrder(retailerUser, similarBrands)

        searchServiceClient.clearRecommendedBrands()
        searchServiceClient.addRecommendedBrands(downrankedOrder.map { it.toToken<BRAND>() })

        return getBrandTokensFromSimilarBrandsCarousel(retailerUser.getBrandPage(brandToken = targetBrand.token))
    }

    /**
     * Uses the real, shared [BrandIncrementalityExclusionRule] (the same rule the search service's ranking boost
     * consults) to determine which of [similarBrands] are currently hidden for [retailerUser], and returns the
     * order the search service's down-ranking is expected to produce: visible brands first, hidden brands appended
     * at the end.
     */
    private fun simulateDownrankedOrder(retailerUser: RetailerUserTester, similarBrands: List<BrandEvent>): List<String> {
        val layoutBrands = similarBrands.map { testSetupHelper.getLayoutBrand(it) }
        val rules: Set<BrandExclusionRule> = setOf(brandIncrementalityExclusionRuleFactory)
            .createRulesForRetailer(retailerUser.token)
        val (visible, hidden) = rules.removeExcludedLayoutBrandsAndReturnExclusions(layoutBrands)

        return visible.map { it.token!! } + hidden.map { it.brandToken.id }
    }

    private fun getBrandTokensFromSimilarBrandsCarousel(response: BrandPageLayoutResponse): List<String?> {
        return response
            .layoutElements
            .single { it.onClickEventName!!.endsWith("_brand_screen_similar_brands_carousel") }
            .layoutElementData
            .map { it.brandTile!!.token }
    }
}
