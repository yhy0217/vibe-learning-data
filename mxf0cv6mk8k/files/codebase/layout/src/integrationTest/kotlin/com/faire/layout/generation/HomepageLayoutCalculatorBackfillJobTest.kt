package com.faire.layout.generation

import com.faire.cluster.lock.GlobalLock
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.seedMap
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.OnClickEventNames.HOMEPAGE_SHORTCUTS
import com.faire.layout.OnClickEventNames.RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.homepage.FrequentRecentSearchesDynamoBackedDataProvider
import com.faire.layout.homepage.HomepageShortcutsRecommenderTestUtils
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.LayoutElementRefreshTracker
import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutElement
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.rfc3339.Timestamp
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTableFor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomepageLayoutCalculatorBackfillJobTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var componentRecommenderDataDynamoProvider: ComponentRecommenderDataDynamoProvider

    @Inject
    private lateinit var layoutElementRefreshTracker: LayoutElementRefreshTracker

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var globalLock: GlobalLock

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var frequentRecentSearchesDynamoBackedDataProvider: FrequentRecentSearchesDynamoBackedDataProvider

    @Inject
    private lateinit var homepageShortcutsRecommenderTestUtils: HomepageShortcutsRecommenderTestUtils

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        dynamoDBTableFactory.recreateTableFor(componentRecommenderDataDynamoProvider)
        val testBrands = (1..20).map { testSetupHelper.createBrand() }
        val testProducts = testBrands.map { testSetupHelper.createProductForBrand(it.token) }

        retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createUser(
            retailerToken = retailerUser.token,
            userToken = retailerUser.getBasicUser().token!!.toToken<USER>(),
        )

        // Seed streaming store with clicked products -> eligibility for recently viewed carousel
        streamingFeatureStoreServiceClient.setClickedProducts(
            testProducts.take(10).map { product ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(
                        productToken = product.token.id,
                        taxonomyTypeToken = product.taxonomyTypeToken?.id,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `full re-generation is performed when recommenders is empty`() {
        runHomepageLayoutCalculatorBackfillJob()
        val homepageRecommenderData = componentRecommenderDataDynamoProvider.list(
            identifier = retailerUser.token.id,
            displayPage = ComponentDisplayPage.HOMEPAGE,
            platforms = setOf(null),
        )
        assertThat(homepageRecommenderData.map { it.onClickEventName }).containsExactlyInAnyOrderElementsOf(
            listOf(
                HOMEPAGE_SHORTCUTS,
                RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN,
            ),
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `only elements in recommenders get refreshed when there is computed homepage`() {
        runHomepageLayoutCalculatorBackfillJob()
        val lastRefresh1 = layoutElementRefreshTracker.getRefreshDate(
            retailerUser.token.id,
            LayoutElement.DisplayPage.HOMEPAGE,
        )
        assertThat(lastRefresh1).isNotNull()
        val homepageRecommenderData1 = componentRecommenderDataDynamoProvider.list(
            identifier = retailerUser.token.id,
            displayPage = ComponentDisplayPage.HOMEPAGE,
            platforms = setOf(null),
        )
        assertThat(homepageRecommenderData1.map { it.onClickEventName }).containsExactlyInAnyOrderElementsOf(
            listOf(
                HOMEPAGE_SHORTCUTS,
                RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN,
            ),
        )
        val shortcuts1 = homepageRecommenderData1
            .filterIsInstance<LayoutElementRecommenderDataInterface>()
            .firstOrNull { it.onClickEventName == HOMEPAGE_SHORTCUTS }!!
            .layoutElement
        val shortcutsSearchTokensBefore = shortcuts1.tokens.filter { it.startsWith("search:") }
        // Add a new search term to the table so shortcuts content would change if refreshed
        val newSearchTerm = "backfillrefresh"
        homepageShortcutsRecommenderTestUtils.setUpQuery(newSearchTerm, 2)
        dataProviderTester.insertIntoDynamo(
            frequentRecentSearchesDynamoBackedDataProvider,
            mapOf(retailerUser.token to listOf(newSearchTerm)),
        )
        frequentRecentSearchesDynamoBackedDataProvider.invalidateAll()

        // First limited refresh: only recently viewed carousel, not shortcuts
        runHomepageLayoutCalculatorBackfillJob(
            recommenders = setOf("RecentlyViewedProductsSduiRecommenderV2"),
        )
        val lastRefresh2 = layoutElementRefreshTracker.getRefreshDate(
            retailerUser.token.id,
            LayoutElement.DisplayPage.HOMEPAGE,
        )
        assertThat(lastRefresh2).isEqualTo(lastRefresh1)
        val homepageRecommenderData2 = componentRecommenderDataDynamoProvider.list(
            identifier = retailerUser.token.id,
            displayPage = ComponentDisplayPage.HOMEPAGE,
            platforms = setOf(null),
        )
        assertThat(homepageRecommenderData2.map { it.onClickEventName }).containsExactlyInAnyOrderElementsOf(
            listOf(
                HOMEPAGE_SHORTCUTS,
                RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN,
            ),
        )
        // Shortcuts were not refreshed (only RecentlyViewedProductsSduiRecommenderV2 was), so search tokens unchanged
        val shortcuts2 = homepageRecommenderData2
            .filterIsInstance<LayoutElementRecommenderDataInterface>()
            .firstOrNull { it.onClickEventName == HOMEPAGE_SHORTCUTS }!!
            .layoutElement
        val shortcutsSearchTokensAfterFirstRefresh = shortcuts2.tokens.filter { it.startsWith("search:") }
        assertThat(shortcutsSearchTokensAfterFirstRefresh).isEqualTo(shortcutsSearchTokensBefore)
        // Second limited refresh: only shortcuts recommender — homepage shortcuts gets the new search term
        runHomepageLayoutCalculatorBackfillJob(recommenders = setOf("HomepageShortcutsRecommender"))
        val homepageRecommenderData3 = componentRecommenderDataDynamoProvider.list(
            identifier = retailerUser.token.id,
            displayPage = ComponentDisplayPage.HOMEPAGE,
            platforms = setOf(null),
        )
        val shortcuts3 = homepageRecommenderData3
            .filterIsInstance<LayoutElementRecommenderDataInterface>()
            .firstOrNull { it.onClickEventName == HOMEPAGE_SHORTCUTS }!!
            .layoutElement
        val shortcutsSearchTokensAfterSecondRefresh = shortcuts3.tokens.filter { it.startsWith("search:") }
        assertThat(shortcutsSearchTokensAfterSecondRefresh).isNotEmpty()
        assertThat(shortcutsSearchTokensAfterSecondRefresh).anySatisfy { assertThat(it).contains(newSearchTerm) }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    @WithLogLevel(LogLevel.INFO)
    fun `The lock will prevent multiple jobs running at the same time`() {
        // This will acquire the lock for 30s
        // Any attempts to acquire it in the meanwhile will create a warning message
        globalLock.tryAcquire(
            lockName = "layout_generation_${retailerUser.token.id}_HOMEPAGE",
            lockDurationMillis = Duration.ofSeconds(30).toMillis(),
        )

        runHomepageLayoutCalculatorBackfillJob()

        // HomepageLayoutCalculatorBackfillJob fails to generate homepage
        // Last refresh remains unchanged and nothing gets stored in dynamo
        assertThat(TestWarningAppender.takeLastEntry()?.message).isEqualTo(
            "Failed to acquire lock for layout generation for identifier ${retailerUser.token.id} in HOMEPAGE",
        )
        val lastRefresh = layoutElementRefreshTracker.getRefreshDate(
            retailerUser.token.id,
            LayoutElement.DisplayPage.HOMEPAGE,
        )
        assertThat(lastRefresh).isNull()
        val storedHomepageLayout = componentRecommenderDataDynamoProvider.list(
            identifier = retailerUser.token.id,
            displayPage = ComponentDisplayPage.HOMEPAGE,
            platforms = setOf(null),
        )
        assertThat(storedHomepageLayout).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `localeKey exists in seedmap`() {
        val localeKey = LocaleKey.GERMAN
        runHomepageLayoutCalculatorBackfillJob()
        val job1 = jobPublisher.mostRecentPublishedJob<HomepageLayoutCalculatorBackfillJob>()
        assertThat(job1.seedMap()).doesNotContain(localeKey.seedMap().entries.first())

        clock.advance(1, TimeUnit.DAYS)
        runHomepageLayoutCalculatorBackfillJob(localeKey = localeKey)
        val job2 = jobPublisher.mostRecentPublishedJob<HomepageLayoutCalculatorBackfillJob>()
        assertThat(job2.seedMap()).contains(localeKey.seedMap().entries.first())
    }

    private fun runHomepageLayoutCalculatorBackfillJob(
        recommenders: Set<String>? = null,
        localeKey: LocaleKey? = null,
    ) {
        retailerUser.inSession {
            jobPublisher.publish(
                HomepageLayoutCalculatorBackfillJob(
                    identifier = retailerUser.token.id,
                    recommenderClassesToUpdate = recommenders?.joinToString(","),
                    localeKey = localeKey,
                ),
            )
        }
    }
}
