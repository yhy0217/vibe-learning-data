package com.faire.layout.thematic_ideas

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.getTimestamp
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.OrderItem
import com.faire.proto.data.PreSignUpActivity
import com.faire.proto.data.PreSignUpActivity.PreSignUpActivityType.SIGNUP
import com.faire.proto.data.Retailer.ReportedCreationTime.OPENING_SOON
import com.faire.retailers.pre_signup_activities.PreSignUpActivitiesV2DynamoBackedDataProvider
import com.faire.retailers.profile.RetailerProfileUpdate
import com.faire.retailers.profile.RetailerProfileWriter
import com.faire.retailers.thematic_ideas.ThematicIdeasCoreSetting.BATCH_THEMATIC_IDEAS_GENERATION_CHUNK_SIZE
import com.faire.retailers.thematic_ideas.ThematicIdeasCoreSetting.ENABLE_THEMATIC_IDEAS_GENERATION_FOR_RETAILER
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class NuxAndOpeningSoonThematicIdeasBackfillTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var preSignUpActivitiesV2DynamoBackedDataProvider: PreSignUpActivitiesV2DynamoBackedDataProvider

    @Inject
    private lateinit var retailerProfileWriter: RetailerProfileWriter

    @Test
    fun `publishes a job for a retailer that has never ordered and was active in the last 30 days`() {
        val retailer = testSetupHelper.createRetailer(firstOrderAt = null)
        markActive(retailer.token, clock.currentDateTime().minusDays(29))

        runBackfill()

        val published = publishedJobs()
        assertThat(published.map { it.retailerToken() }).containsExactly(retailer.token)
        assertThat(published.single().generationData.isSignupGeneration).isFalse()
    }

    @Test
    fun `publishes a job for a never-ordered retailer active via a brand visit only`() {
        val retailer = testSetupHelper.createRetailer(firstOrderAt = null)
        testSetupHelper.createRetailerBrandVisit(
            retailerToken = retailer.token,
            brandToken = Token.generate<BRAND>(),
            visitedAt = clock.currentDateTime().minusDays(1),
        )

        runBackfill()

        val published = publishedJobs()
        assertThat(published.map { it.retailerToken() }).containsExactly(retailer.token)
    }

    @Test
    fun `publishes a job for a never-ordered retailer active via a purchase only`() {
        val retailer = testSetupHelper.createRetailer(firstOrderAt = null)
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailer.token,
            brandToken = Token.generate<BRAND>(),
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            state = OrderItem.State.SHIPPED,
            now = clock.currentDateTime().minusDays(1),
        )

        runBackfill()

        val published = publishedJobs()
        assertThat(published.map { it.retailerToken() }).containsExactly(retailer.token)
    }

    @Test
    fun `excludes a never-ordered retailer with no activity in the last 30 days`() {
        val inactive = testSetupHelper.createRetailer(firstOrderAt = null)
        markActive(inactive.token, clock.currentDateTime().minusDays(31))
        testSetupHelper.createRetailer(firstOrderAt = null)

        runBackfill()

        assertThat(publishedJobs()).isEmpty()
    }

    @Test
    fun `publishes a job for an F30D retailer`() {
        val retailer = testSetupHelper.createRetailer(
            firstOrderAt = clock.currentDateTime().minusDays(15),
            lastOrderAt = clock.currentDateTime().minusDays(15),
        )

        runBackfill()

        val published = publishedJobs()
        assertThat(published.map { it.retailerToken() }).containsExactly(retailer.token)
    }

    @Test
    fun `publishes a job with the opening-soon fields for an opening-soon retailer`() {
        val retailer = testSetupHelper.createRetailer(
            firstOrderAt = clock.currentDateTime().minusDays(31),
            lastOrderAt = clock.currentDateTime().minusDays(31),
            reportedCreationTime = OPENING_SOON,
        )
        retailerProfileWriter.update(
            retailer.token,
            RetailerProfileUpdate(
                styleQuizStoreType = "Boutique",
                googleStoreType = "Clothing store",
                basedInCountry = "GBR",
                openingYear = 2026,
                openingMonth = 6,
                signupStoreDescription = "A cozy neighborhood boutique.",
            ),
        )

        runBackfill()

        val published = publishedJobs()
        assertThat(published.map { it.retailerToken() }).containsExactly(retailer.token)
        val generationData = published.single().generationData
        assertThat(generationData.styleQuizStoreType).isNull()
        assertThat(generationData.googleStoreType).isEqualTo("Clothing store")
        assertThat(generationData.country).isEqualTo("GBR")
        assertThat(generationData.openingDate).isEqualTo(DateTime(2026, 6, 1, 0, 0).millis)
        assertThat(generationData.signupStoreDescription).isEqualTo("A cozy neighborhood boutique.")
    }

    @Test
    fun `populates profile fields but not the opening date for a NUX retailer`() {
        val retailer = testSetupHelper.createRetailer(firstOrderAt = null)
        markActive(retailer.token, clock.currentDateTime().minusDays(1))
        retailerProfileWriter.update(
            retailer.token,
            RetailerProfileUpdate(
                styleQuizStoreType = "Boutique",
                googleStoreType = "Clothing store",
                openingYear = 2026,
                openingMonth = 6,
            ),
        )

        runBackfill()

        val generationData = publishedJobs().single().generationData
        assertThat(generationData.styleQuizStoreType).isNull()
        assertThat(generationData.googleStoreType).isEqualTo("Clothing store")
        assertThat(generationData.openingDate).isNull()
    }

    @Test
    fun `falls back to the inferred Google store type when none was matched`() {
        val retailer = testSetupHelper.createRetailer(firstOrderAt = null)
        markActive(retailer.token, clock.currentDateTime().minusDays(1))
        retailerProfileWriter.update(
            retailer.token,
            RetailerProfileUpdate(inferredGoogleStoreType = "Gift shop"),
        )

        runBackfill()

        assertThat(publishedJobs().single().generationData.googleStoreType).isEqualTo("Gift shop")
    }

    @Test
    fun `includes pre-signup activities in the generation data`() {
        val retailer = testSetupHelper.createRetailer(firstOrderAt = null)
        markActive(retailer.token, clock.currentDateTime().minusDays(1))
        val v2Activities = listOf(
            PreSignUpActivity(
                type = SIGNUP,
                searchTerm = "candles",
                createdAt = clock.currentDateTime().getTimestamp(),
            ),
        )
        dataProviderTester.insertIntoDynamo(
            preSignUpActivitiesV2DynamoBackedDataProvider,
            mapOf(retailer.token to v2Activities),
        )

        runBackfill()

        val generationData = publishedJobs().single().generationData
        assertThat(generationData.preSignUpActivitiesV2).isEqualTo(v2Activities)
    }

    @Test
    fun `publishes a job for an F30D retailer without recent activity`() {
        val retailer = testSetupHelper.createRetailer(
            firstOrderAt = clock.currentDateTime().minusDays(15),
            lastOrderAt = clock.currentDateTime().minusDays(15),
        )

        runBackfill()

        val published = publishedJobs()
        assertThat(published.map { it.retailerToken() }).containsExactly(retailer.token)
    }

    @Test
    fun `excludes a retailer that is neither NUX, F30D nor opening-soon`() {
        testSetupHelper.createRetailer(
            firstOrderAt = clock.currentDateTime().minusDays(31),
            lastOrderAt = clock.currentDateTime().minusDays(31),
        )

        runBackfill()

        assertThat(publishedJobs()).isEmpty()
    }

    @Test
    fun `excludes an opening-soon retailer who signed up more than 4 months ago`() {
        testSetupHelper.createRetailer(
            firstOrderAt = clock.currentDateTime().minusDays(31),
            lastOrderAt = clock.currentDateTime().minusDays(31),
            reportedCreationTime = OPENING_SOON,
            createdAt = clock.currentDateTime().minusMonths(5),
        )

        runBackfill()

        assertThat(publishedJobs()).isEmpty()
    }

    @Test
    fun `does not publish anything when generation is disabled for retailers`() {
        val retailer = testSetupHelper.createRetailer(firstOrderAt = null)
        markActive(retailer.token, clock.currentDateTime().minusDays(1))
        settingsMutator.writeSingleValue(ENABLE_THEMATIC_IDEAS_GENERATION_FOR_RETAILER, false)

        runBackfill()

        assertThat(publishedJobs()).isEmpty()
    }

    @Test
    fun `staggers publishing by the configured chunk size`() {
        settingsMutator.writeSingleValue(BATCH_THEMATIC_IDEAS_GENERATION_CHUNK_SIZE, 1)
        repeat(2) {
            val retailer = testSetupHelper.createRetailer(firstOrderAt = null)
            markActive(retailer.token, clock.currentDateTime().minusDays(1))
        }

        runBackfill()

        val publishAtTimes = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
            .mapToSet { it.publishAt }
        assertThat(publishAtTimes).hasSize(2)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `dry run logs the eligible retailer tokens without publishing`() {
        val eligible = testSetupHelper.createRetailer(firstOrderAt = null)
        markActive(eligible.token, clock.currentDateTime().minusDays(1))
        val ineligible = testSetupHelper.createRetailer(firstOrderAt = null)
        TestInfoAppender.reset()

        runBackfill(dryRun = true)

        assertThat(publishedJobs()).isEmpty()
        val message = TestInfoAppender.messages.single { it.startsWith("Dry run: would generate thematic ideas") }
        assertThat(message).contains(eligible.token.id)
        assertThat(message).doesNotContain(ineligible.token.id)
    }

    private fun publishedJobs(): List<GenerateRetailerThematicIdeasJob> {
        return jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>().map { it.job }
    }

    private fun runBackfill(dryRun: Boolean = false) {
        backfila.runBackfill<NuxAndOpeningSoonThematicIdeasBackfill>(dryRun = dryRun)
    }

    private fun markActive(retailerToken: Token<RETAILER>, lastPerformedAt: DateTime) {
        testSetupHelper.createRetailerProductVisitData(
            retailerToken = retailerToken,
            productToken = Token.generate<PRODUCT>(),
            lastPerformedAt = lastPerformedAt,
        )
    }
}
