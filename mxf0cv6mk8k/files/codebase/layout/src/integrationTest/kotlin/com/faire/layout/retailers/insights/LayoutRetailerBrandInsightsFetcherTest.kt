package com.faire.layout.retailers.insights

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.event.TestEventBus
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.RetailerBrandInsightQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.BasicUser
import com.faire.proto.retailer.BrandUpdatesSortBy
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.recommendations.recommenders.GenericRecommenderConstants.MAX_RANKER_INPUT
import com.faire.retailers.RetailerBrandFollowEvent
import com.faire.retailers.RetailerBrandInsightPreferenceEvent
import com.faire.retailers.RetailerInsightViewEvent
import com.faire.retailers.insights.LayoutRetailerBrandInsightsFetcher
import com.faire.retailers.insights.RetailerBrandInsightContent.NewProductsContent
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
import com.faire.settings.SettingsMutator
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.Action
import misk.inject.keyOf
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.FakeHttpCall
import misk.web.HttpCall
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Duration
import java.util.Optional
import javax.servlet.http.HttpServletRequest

private const val DEFAULT_BATCH_SIZE = 10
private const val LIMITED_BATCH_SIZE = 2

@MiskTest(startService = true)
@TagProductArea(ProductArea.INSIGHTS_UPDATES_HUB)
internal class LayoutRetailerBrandInsightsFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var layoutRetailerBrandInsightsFetcher: LayoutRetailerBrandInsightsFetcher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScope: ActionScope

    @Test
    fun `getInsightExpirationDateByToken returns correct expiration dates`() {
        // Create test insights with different expiration dates
        val now = clock.currentDateTime()
        val expiresInOneWeek = now.plusDays(7)
        val expiresInTwoWeeks = now.plusDays(14)

        val insightToken1 = testSetupHelper.createRetailerBrandInsight(
            type = InsightType.NEW_PRODUCTS,
            expiresAt = expiresInOneWeek,
        ).token
        val insightToken2 = testSetupHelper.createRetailerBrandInsight(
            type = InsightType.BACK_IN_STOCK,
            expiresAt = expiresInTwoWeeks,
        ).token

        val testInsightTokens = listOf(insightToken1, insightToken2)

        // Get expiration dates using the fetcher
        val expirationDates = layoutRetailerBrandInsightsFetcher.getInsightExpirationDateByToken(testInsightTokens)

        // Verify results
        assertThat(expirationDates).hasSize(2)
        assertThat(expirationDates[insightToken1]).isEqualTo(expiresInOneWeek)
        assertThat(expirationDates[insightToken2]).isEqualTo(expiresInTwoWeeks)
    }

    @Test
    fun `eligible insight brands include followed brands`() {
        val retailer = testSetupHelper.createRetailer()
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()

        testSetupHelper.createRetailerBrandFollow(
            retailerToken = retailer.token,
            brandToken = brand1.token,
        )
        testSetupHelper.createRetailerBrandFollow(
            retailerToken = retailer.token,
            brandToken = brand2.token,
        )

        testSetupHelper.createRetailerBrandInsight(retailerToken = retailer.token, brandToken = brand1.token)
        testSetupHelper.createRetailerBrandInsight(retailerToken = retailer.token, brandToken = brand2.token)

        val result = fetchEligibleBrands(retailer.token)

        assertThat(result).containsExactlyInAnyOrder(brand1.token, brand2.token)
    }

    @Test
    fun `eligible insight brands exclude brands to ignore`() {
        val retailer = testSetupHelper.createRetailer()
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()

        testSetupHelper.createRetailerBrandFollow(
            retailerToken = retailer.token,
            brandToken = brand1.token,
        )
        testSetupHelper.createRetailerBrandFollow(
            retailerToken = retailer.token,
            brandToken = brand2.token,
        )

        testSetupHelper.createRetailerBrandInsight(retailerToken = retailer.token, brandToken = brand1.token)
        testSetupHelper.createRetailerBrandInsight(retailerToken = retailer.token, brandToken = brand2.token)

        val result = fetchEligibleBrands(
            retailerToken = retailer.token,
            brandsToIgnore = setOf(brand1.token),
        )

        assertThat(result).containsExactly(brand2.token)
    }

    @Test
    fun `eligible insight brands exclude deleted follows`() {
        val retailer = testSetupHelper.createRetailer()
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()

        testSetupHelper.createRetailerBrandFollow(
            retailerToken = retailer.token,
            brandToken = brand1.token,
        )
        val follow2 = testSetupHelper.createRetailerBrandFollow(
            retailerToken = retailer.token,
            brandToken = brand2.token,
        )
        testSetupHelper.deleteRetailerBrandFollow(follow2)

        testSetupHelper.createRetailerBrandInsight(retailerToken = retailer.token, brandToken = brand1.token)
        testSetupHelper.createRetailerBrandInsight(retailerToken = retailer.token, brandToken = brand2.token)

        val result = fetchEligibleBrands(retailer.token)

        assertThat(result).containsExactly(brand1.token)
    }

    @Test
    fun `getUnseenUpdatesCount returns count of unseen insights`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()

        testSetupHelper.createRetailerBrandFollow(
            retailerToken = retailer.token,
            brandToken = brand.token,
        )

        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.NEW_PRODUCTS,
        )
        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.BACK_IN_STOCK,
        )

        val count = layoutRetailerBrandInsightsFetcher.getUnseenUpdatesCount(
            retailerToken = retailer.token,
            insightTypes = null,
        )

        assertThat(count).isEqualTo(2)
    }

    @Test
    fun `getUnseenUpdatesCount filters by insight type`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()

        testSetupHelper.createRetailerBrandFollow(
            retailerToken = retailer.token,
            brandToken = brand.token,
        )

        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.NEW_PRODUCTS,
        )
        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.BACK_IN_STOCK,
        )

        val count = layoutRetailerBrandInsightsFetcher.getUnseenUpdatesCount(
            retailerToken = retailer.token,
            insightTypes = setOf(InsightType.NEW_PRODUCTS),
        )

        assertThat(count).isEqualTo(1)
    }

    @Test
    fun `getActiveInsightsForRetailerAndBrands returns brands with active insights`() {
        val retailer = testSetupHelper.createRetailer()
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val brandWithoutInsight = testSetupHelper.createBrand()

        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand1.token,
            type = InsightType.NEW_PRODUCTS,
        )
        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand2.token,
            type = InsightType.NEW_PRODUCTS,
        )

        val brandTokens = setOf(brand1.token, brand2.token, brandWithoutInsight.token)
        val result = layoutRetailerBrandInsightsFetcher.getActiveInsightsForRetailerAndBrands(
            retailerToken = retailer.token,
            brandTokens = brandTokens,
            insightType = InsightType.NEW_PRODUCTS,
            now = clock.currentDateTime(),
        )

        assertThat(result).containsExactlyInAnyOrder(brand1.token, brand2.token)
    }

    @Test
    fun `getActiveInsightsForRetailerAndBrands filters by insight type`() {
        val retailer = testSetupHelper.createRetailer()
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()

        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand1.token,
            type = InsightType.NEW_PRODUCTS,
        )
        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand2.token,
            type = InsightType.BACK_IN_STOCK,
        )

        val filteredBrandTokens = setOf(brand1.token, brand2.token)
        val result = layoutRetailerBrandInsightsFetcher.getActiveInsightsForRetailerAndBrands(
            retailerToken = retailer.token,
            brandTokens = filteredBrandTokens,
            insightType = InsightType.NEW_PRODUCTS,
            now = clock.currentDateTime(),
        )

        assertThat(result).containsExactly(brand1.token)
    }

    @Test
    fun `getActiveInsightsForRetailerAndBrands excludes expired insights`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()

        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.NEW_PRODUCTS,
            expiresAt = clock.currentDateTime().minusDays(1),
        )

        val expiredBrandTokens = setOf(brand.token)
        val result = layoutRetailerBrandInsightsFetcher.getActiveInsightsForRetailerAndBrands(
            retailerToken = retailer.token,
            brandTokens = expiredBrandTokens,
            insightType = InsightType.NEW_PRODUCTS,
            now = clock.currentDateTime(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `getUnseenUpdatesCount excludes insights marked seen via replicated retailer insight view event`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createRetailerBrandFollow(retailerToken = retailer.token, brandToken = brand.token)

        val seenInsight = testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.NEW_PRODUCTS,
        )
        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.BACK_IN_STOCK,
        )

        assertThat(
            layoutRetailerBrandInsightsFetcher.getUnseenUpdatesCount(retailerToken = retailer.token, insightTypes = null),
        ).isEqualTo(2)

        // Simulates the monolith's mark-seen write emitting the existing RetailerInsightViewEvent, which
        // Layout's RetailerInsightViewEventConsumer replicates into DbRetailerInsightView.
        eventBus.simulatePublish(
            RetailerInsightViewEvent(
                retailerToken = retailer.token,
                insightToken = seenInsight.token,
                createdAt = clock.currentDateTime(),
                version = 0L,
            ),
        )

        assertThat(
            layoutRetailerBrandInsightsFetcher.getUnseenUpdatesCount(retailerToken = retailer.token, insightTypes = null),
        ).isEqualTo(1)
    }

    @Test
    fun `getInsightsByCursor marks a replicated seen insight as seen on subsequent recency fetch`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createRetailerBrandFollow(retailerToken = retailer.token, brandToken = brand.token)

        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val insight = testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.NEW_PRODUCTS,
            content = gson.toJson(NewProductsContent(productTokens = setOf(product.token))),
        )

        eventBus.simulatePublish(
            RetailerInsightViewEvent(
                retailerToken = retailer.token,
                insightToken = insight.token,
                createdAt = clock.currentDateTime(),
                version = 0L,
            ),
        )
        // RECENCY's "seen" check requires the view's createdAt to be strictly before the cursor's
        // firstPageLoad (which defaults to "now" for a first-page request), so advance the clock past
        // the mark-seen event before fetching.
        clock.advance(Duration.ofSeconds(1))

        val sessionData = sessionDataProvider.set(BasicUser(token = Token.generate<USER>().id), retailerToken = retailer.token)
        val (results, _) = inActionScope(sessionData) {
            layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = null,
                retailerToken = retailer.token,
                requestId = "request-id",
                pageSize = 10,
                sortBy = BrandUpdatesSortBy.RECENCY,
            )
        }

        assertThat(results).hasSize(1)
        assertThat(results.single().isInsightSeen).isTrue()
    }

    @Test
    fun `seen state replicated during one session is correctly reflected for a different session on the same retailer`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createRetailerBrandFollow(retailerToken = retailer.token, brandToken = brand.token)

        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val insight = testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.NEW_PRODUCTS,
            content = gson.toJson(NewProductsContent(productTokens = setOf(product.token))),
        )

        // First session observes the brand's unseen update.
        sessionDataProvider.set(BasicUser(token = Token.generate<USER>().id), retailerToken = retailer.token)
        assertThat(
            layoutRetailerBrandInsightsFetcher.getUnseenUpdatesCount(retailerToken = retailer.token, insightTypes = null),
        ).isEqualTo(1)

        // The retailer marks the insight as seen (simulating the existing monolith write path emitting
        // RetailerInsightViewEvent, which Layout's replication consumer applies).
        eventBus.simulatePublish(
            RetailerInsightViewEvent(
                retailerToken = retailer.token,
                insightToken = insight.token,
                createdAt = clock.currentDateTime(),
                version = 0L,
            ),
        )
        clock.advance(Duration.ofSeconds(1))

        // A second, independent session (different userSessionToken, same retailer) must see the
        // replicated seen-state directly from the DB-backed query; this state is not session-scoped,
        // so it is immediately visible to any session once replication lands.
        val secondSessionData =
            sessionDataProvider.set(BasicUser(token = Token.generate<USER>().id), retailerToken = retailer.token)
        assertThat(
            layoutRetailerBrandInsightsFetcher.getUnseenUpdatesCount(retailerToken = retailer.token, insightTypes = null),
        ).isEqualTo(0)

        val (secondSessionResults, _) = inActionScope(secondSessionData) {
            layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = null,
                retailerToken = retailer.token,
                requestId = "request-id-session-2",
                pageSize = 10,
                sortBy = BrandUpdatesSortBy.RECENCY,
            )
        }
        assertThat(secondSessionResults).hasSize(1)
        assertThat(secondSessionResults.single().isInsightSeen).isTrue()
    }

    @Test
    fun `getInsightsByCursor with useSessionIgnoreCache=false does not exclude brands on a later relevancy page`() {
        val retailer = testSetupHelper.createRetailer()
        val sessionData = sessionDataProvider.set(BasicUser(token = Token.generate<USER>().id), retailerToken = retailer.token)
        followBrandWithUnseenNewProductsInsight(retailer.token)
        followBrandWithUnseenNewProductsInsight(retailer.token)
        clock.advance(Duration.ofSeconds(1))

        val brandsAfterIgnoredCacheCall = inActionScope(sessionData) {
            layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = null,
                retailerToken = retailer.token,
                requestId = "no-cache-read",
                pageSize = 1,
                sortBy = BrandUpdatesSortBy.RELEVANCY,
                useSessionIgnoreCache = false,
            )
            layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = null,
                retailerToken = retailer.token,
                requestId = "fresh-page-load",
                pageSize = 10,
                sortBy = BrandUpdatesSortBy.RELEVANCY,
                isFirstPageLoad = true,
            ).first.map { it.brandToken }
        }

        assertThat(brandsAfterIgnoredCacheCall).hasSize(2)
    }

    @Test
    fun `getInsightsByCursor with useSessionIgnoreCache=true excludes brands shown on earlier pages`() {
        val retailer = testSetupHelper.createRetailer()
        val sessionData = sessionDataProvider.set(BasicUser(token = Token.generate<USER>().id), retailerToken = retailer.token)
        followBrandWithUnseenNewProductsInsight(retailer.token)
        followBrandWithUnseenNewProductsInsight(retailer.token)
        followBrandWithUnseenNewProductsInsight(retailer.token)
        clock.advance(Duration.ofSeconds(1))

        val (firstBrand, secondBrand) = inActionScope(sessionData) {
            val (firstPage, nextPageCursor) = layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = null,
                retailerToken = retailer.token,
                requestId = "real-read",
                pageSize = 1,
                sortBy = BrandUpdatesSortBy.RELEVANCY,
                isFirstPageLoad = true,
            )
            val second = layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = nextPageCursor,
                retailerToken = retailer.token,
                requestId = "real-read-2",
                pageSize = 1,
                sortBy = BrandUpdatesSortBy.RELEVANCY,
            ).first.single().brandToken
            Pair(firstPage.single().brandToken, second)
        }

        assertThat(secondBrand).isNotEqualTo(firstBrand)
    }

    @Test
    fun `getInsightsByCursor keeps an earlier scroll's pagination isolated from a fresh page load`() {
        val retailer = testSetupHelper.createRetailer()
        val sessionData = sessionDataProvider.set(BasicUser(token = Token.generate<USER>().id), retailerToken = retailer.token)
        // Three brands so that, after the first page excludes one, two still remain for the second page
        // to find (pageSize + 1 = 2), keeping it on the pure relevancy path rather than falling back to
        // recency (which would mask the exclusion by re-showing the already-shown brand).
        followBrandWithUnseenNewProductsInsight(retailer.token)
        followBrandWithUnseenNewProductsInsight(retailer.token)
        followBrandWithUnseenNewProductsInsight(retailer.token)
        clock.advance(Duration.ofSeconds(1))

        val (firstBrand, secondBrand) = inActionScope(sessionData) {
            val (firstPage, nextPageCursor) = layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = null,
                retailerToken = retailer.token,
                requestId = "real-read-1",
                pageSize = 1,
                sortBy = BrandUpdatesSortBy.RELEVANCY,
                isFirstPageLoad = true,
            )
            clock.advance(Duration.ofMillis(1))
            layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = null,
                retailerToken = retailer.token,
                requestId = "overlapping-fresh-read",
                pageSize = 1,
                sortBy = BrandUpdatesSortBy.RELEVANCY,
                isFirstPageLoad = true,
            )
            val second = layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = nextPageCursor,
                retailerToken = retailer.token,
                requestId = "real-read-2",
                pageSize = 1,
                sortBy = BrandUpdatesSortBy.RELEVANCY,
            ).first.single().brandToken
            Pair(firstPage.single().brandToken, second)
        }

        assertThat(secondBrand).isNotEqualTo(firstBrand)
    }

    @Test
    fun `getInsightsByCursor returns every brand again when the surface is reloaded in the same session`() {
        val retailer = testSetupHelper.createRetailer()
        val sessionData = sessionDataProvider.set(BasicUser(token = Token.generate<USER>().id), retailerToken = retailer.token)
        followBrandWithUnseenNewProductsInsight(retailer.token)
        followBrandWithUnseenNewProductsInsight(retailer.token)
        clock.advance(Duration.ofSeconds(1))

        val (firstPageBrands, reloadedPageBrands) = inActionScope(sessionData) {
            val firstPage = layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = null,
                retailerToken = retailer.token,
                requestId = "first-page-load",
                pageSize = 10,
                sortBy = BrandUpdatesSortBy.RELEVANCY,
                isFirstPageLoad = true,
            ).first.map { it.brandToken }
            val reloadedPage = layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = null,
                retailerToken = retailer.token,
                requestId = "second-page-load",
                pageSize = 10,
                sortBy = BrandUpdatesSortBy.RELEVANCY,
                isFirstPageLoad = true,
            ).first.map { it.brandToken }
            Pair(firstPage, reloadedPage)
        }

        assertThat(firstPageBrands).hasSize(2)
        assertThat(reloadedPageBrands).containsExactlyInAnyOrderElementsOf(firstPageBrands)
    }

    @Test
    fun `getInsightsByCursor returns enriched product tiles, not just the product token`() {
        val retailer = testSetupHelper.createRetailer()
        val sessionData = sessionDataProvider.set(BasicUser(token = Token.generate<USER>().id), retailerToken = retailer.token)
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createRetailerBrandFollow(retailerToken = retailer.token, brandToken = brand.token)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, name = "Enriched Product")
        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.NEW_PRODUCTS,
            content = gson.toJson(NewProductsContent(productTokens = setOf(product.token))),
        )
        clock.advance(Duration.ofSeconds(1))

        val results = inActionScope(sessionData) {
            layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = null,
                retailerToken = retailer.token,
                requestId = "request-id",
                pageSize = 1,
                sortBy = BrandUpdatesSortBy.RELEVANCY,
                useSessionIgnoreCache = false,
            ).first
        }

        assertThat(results).hasSize(1)
        val productTiles = results.single().productTiles
        assertThat(productTiles.map { it.product?.token }).containsExactly(product.token.id)
        assertThat(productTiles.map { it.product?.name }).containsExactly("Enriched Product")
    }

    @Test
    fun `eligible insight candidates exclude muted ignored deleted and other retailer brands before the limit`() {
        val retailer = testSetupHelper.createRetailer()
        val otherRetailer = testSetupHelper.createRetailer()
        val oldestBrand = Token.generate<BRAND>()
        val newestBrand = Token.generate<BRAND>()
        val mutedBrand = Token.generate<BRAND>()
        val ignoredBrand = Token.generate<BRAND>()
        testSetupHelper.createRetailerBrandFollow(retailer.token, oldestBrand)
        clock.advance(Duration.ofSeconds(1))
        testSetupHelper.createRetailerBrandFollow(retailer.token, newestBrand)
        testSetupHelper.createRetailerBrandFollow(retailer.token, mutedBrand)
        testSetupHelper.createRetailerBrandFollow(retailer.token, ignoredBrand)
        val deletedBrand = Token.generate<BRAND>()
        val deletedFollow = testSetupHelper.createRetailerBrandFollow(retailer.token, deletedBrand)
        testSetupHelper.deleteRetailerBrandFollow(deletedFollow)
        testSetupHelper.createRetailerBrandFollow(otherRetailer.token, Token.generate())
        eventBus.simulatePublish(
            RetailerBrandInsightPreferenceEvent(
                retailerToken = retailer.token,
                brandToken = mutedBrand,
                isMuted = true,
                version = 1L,
            ),
        )
        eventBus.simulatePublish(
            RetailerBrandInsightPreferenceEvent(
                retailerToken = otherRetailer.token,
                brandToken = newestBrand,
                isMuted = true,
                version = 1L,
            ),
        )

        listOf(oldestBrand, newestBrand, mutedBrand, ignoredBrand, deletedBrand).forEach {
            testSetupHelper.createRetailerBrandInsight(retailerToken = retailer.token, brandToken = it)
        }

        val brands = fetchEligibleBrands(
            retailerToken = retailer.token,
            brandsToIgnore = setOf(ignoredBrand),
            batchSize = LIMITED_BATCH_SIZE,
        )

        assertThat(brands).containsExactlyInAnyOrder(oldestBrand, newestBrand)
    }

    @Test
    fun `eligible insight candidate limit applies after brand deduplication`() {
        val retailer = testSetupHelper.createRetailer()
        val brands = List(3) { Token.generate<BRAND>() }
        for (brand in brands) {
            testSetupHelper.createRetailerBrandFollow(retailer.token, brand)
            testSetupHelper.createRetailerBrandInsight(retailerToken = retailer.token, brandToken = brand)
            testSetupHelper.createRetailerBrandInsight(retailerToken = retailer.token, brandToken = brand)
        }

        val candidates = fetchEligibleBrands(
            retailerToken = retailer.token,
            batchSize = LIMITED_BATCH_SIZE,
        )

        with(assertThat(candidates)) {
            hasSize(2)
            doesNotHaveDuplicates()
            isSubsetOf(brands)
        }
    }

    @ParameterizedTest
    @EnumSource(value = BrandUpdatesSortBy::class, names = ["RECENCY", "RELEVANCY"])
    fun `insight selection filters follows without updates before the candidate limit`(sortBy: BrandUpdatesSortBy) {
        val retailer = testSetupHelper.createRetailer()
        val sessionData = sessionDataProvider.set(BasicUser(token = Token.generate<USER>().id), retailerToken = retailer.token)
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createRetailerBrandFollow(retailer.token, brand.token)
        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.NEW_PRODUCTS,
            content = gson.toJson(NewProductsContent(productTokens = setOf(product.token))),
        )
        clock.advance(Duration.ofSeconds(1))
        eventBus.simulatePublishBatch(
            List(MAX_RANKER_INPUT + 1) {
                RetailerBrandFollowEvent(
                    retailerToken = retailer.token,
                    brandToken = Token.generate(),
                    version = 0L,
                    deleted = false,
                    updatedAt = clock.currentDateTime(),
                )
            },
        )
        clock.advance(Duration.ofSeconds(1))

        val results = inActionScope(sessionData) {
            layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = null,
                retailerToken = retailer.token,
                requestId = "eligible-after-many-follows",
                pageSize = 1,
                sortBy = sortBy,
                useSessionIgnoreCache = false,
            ).first
        }

        assertThat(results.map { it.brandToken }).containsExactly(brand.token.id)
    }

    @Test
    fun `recency cursor preserves insight order and pages while excluding muted brands`() {
        val retailer = testSetupHelper.createRetailer()
        val sessionData = sessionDataProvider.set(BasicUser(token = Token.generate<USER>().id), retailerToken = retailer.token)
        val olderBrand = followBrandWithUnseenNewProductsInsight(retailer.token)
        clock.advance(Duration.ofSeconds(1))
        val newerBrand = followBrandWithUnseenNewProductsInsight(retailer.token)
        clock.advance(Duration.ofSeconds(1))
        val mutedBrand = followBrandWithUnseenNewProductsInsight(retailer.token)
        eventBus.simulatePublish(
            RetailerBrandInsightPreferenceEvent(
                retailerToken = retailer.token,
                brandToken = mutedBrand,
                isMuted = true,
                version = 1L,
            ),
        )

        assertThat(layoutRetailerBrandInsightsFetcher.getUnseenUpdatesCount(retailer.token)).isEqualTo(2)
        clock.advance(Duration.ofSeconds(1))

        val (firstPage, secondPage) = inActionScope(sessionData) {
            val first = layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = null,
                retailerToken = retailer.token,
                requestId = "first-recency-page",
                pageSize = 1,
                sortBy = BrandUpdatesSortBy.RECENCY,
            )
            assertThat(first.second).isNotNull()
            val second = layoutRetailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = first.second,
                retailerToken = retailer.token,
                requestId = "second-recency-page",
                pageSize = 1,
                sortBy = BrandUpdatesSortBy.RECENCY,
            )
            first to second
        }

        assertThat(firstPage.first.map { it.brandToken }).containsExactly(newerBrand.id)
        assertThat(secondPage.first.map { it.brandToken }).containsExactly(olderBrand.id)
        assertThat(secondPage.second).isNull()
    }

    private fun <T> inActionScope(sessionData: SessionData, block: () -> T): T {
        return actionScope.create(
            mapOf(
                keyOf<HttpCall>() to FakeHttpCall(requestHeaders = Headers.Builder().build()),
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
                seedMapEntry(Optional.empty<HttpServletRequest>()),
            ),
        ).inScope { block() }
    }

    private fun followBrandWithUnseenNewProductsInsight(retailerToken: Token<RETAILER>): Token<BRAND> {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createRetailerBrandFollow(retailerToken = retailerToken, brandToken = brand.token)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailerToken,
            brandToken = brand.token,
            type = InsightType.NEW_PRODUCTS,
            content = gson.toJson(NewProductsContent(productTokens = setOf(product.token))),
        )
        return brand.token
    }

    @Test
    fun `getUnseenUpdatesCount excludes NEW_TO_FAIRE_SOURCE insights when the retailer is not eligible`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createRetailerBrandFollow(retailerToken = retailer.token, brandToken = brand.token)

        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.NEW_PRODUCTS,
        )
        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.NEW_TO_FAIRE_SOURCE,
        )

        // Before the retailer loses Faire Source eligibility, both insights count as unseen, including NEW_TO_FAIRE_SOURCE.
        assertThat(
            layoutRetailerBrandInsightsFetcher.getUnseenUpdatesCount(retailerToken = retailer.token, insightTypes = null),
        ).isEqualTo(2)

        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)

        assertThat(
            layoutRetailerBrandInsightsFetcher.getUnseenUpdatesCount(retailerToken = retailer.token, insightTypes = null),
        ).isEqualTo(1)
    }

    private fun fetchEligibleBrands(
        retailerToken: Token<RETAILER>,
        brandsToIgnore: Set<Token<BRAND>> = setOf(),
        batchSize: Int = DEFAULT_BATCH_SIZE,
    ): List<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            RetailerBrandInsightQueries.getFollowedBrandsWithUnseenUpdates(
                session = session,
                retailerToken = retailerToken,
                brandsToIgnore = brandsToIgnore,
                now = clock.currentDateTime(),
                insightTypes = null,
                batchSize = batchSize,
            )
        }
    }
}
