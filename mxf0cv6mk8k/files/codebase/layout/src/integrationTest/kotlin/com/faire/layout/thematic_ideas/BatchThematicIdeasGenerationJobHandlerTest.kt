package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.getTimestamp
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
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
import com.faire.retailers.RetailerEvent
import com.faire.retailers.pre_signup_activities.PreSignUpActivitiesDynamoBackedDataProvider
import com.faire.retailers.pre_signup_activities.PreSignUpActivitiesV2DynamoBackedDataProvider
import com.faire.retailers.pre_signup_activities.PreSignUpActivityProviderKey
import com.faire.retailers.profile.RetailerProfileUpdate
import com.faire.retailers.profile.RetailerProfileWriter
import com.faire.retailers.thematic_ideas.ThematicIdeasCoreSetting.BATCH_THEMATIC_IDEAS_GENERATION_CHUNK_SIZE
import com.faire.retailers.thematic_ideas.ThematicIdeasCoreSetting.ENABLE_THEMATIC_IDEAS_GENERATION_FOR_RETAILER
import com.faire.retailers.thematic_ideas.ThematicIdeasCoreSetting.THEMATIC_IDEAS_MIN_RETAILER_CREATED_AT_MILLIS
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class BatchThematicIdeasGenerationJobHandlerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var handler: BatchThematicIdeasGenerationJobHandler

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
    private lateinit var preSignUpActivitiesDynamoBackedDataProvider: PreSignUpActivitiesDynamoBackedDataProvider

    @Inject
    private lateinit var preSignUpActivitiesV2DynamoBackedDataProvider: PreSignUpActivitiesV2DynamoBackedDataProvider

    @Inject
    private lateinit var retailerProfileWriter: RetailerProfileWriter

    @Test
    fun `publishes a job with pre-signup activities for an F30D retailer active in the last 24 hours`() {
        val retailer = createF30dRetailer()
        markActive(retailer.token, clock.currentDateTime().minusHours(1))
        val v1Activity = PreSignUpActivity(
            type = SIGNUP,
            searchTerm = "candles",
            createdAt = clock.currentDateTime().getTimestamp(),
        )
        val v2Activities = listOf(
            PreSignUpActivity(
                type = SIGNUP,
                searchTerm = "candles v2",
                createdAt = clock.currentDateTime().getTimestamp(),
            ),
        )
        dataProviderTester.insertIntoDynamo(
            preSignUpActivitiesDynamoBackedDataProvider,
            mapOf(PreSignUpActivityProviderKey(retailer.token, SIGNUP) to v1Activity),
        )
        dataProviderTester.insertIntoDynamo(
            preSignUpActivitiesV2DynamoBackedDataProvider,
            mapOf(retailer.token to v2Activities),
        )

        handler.handle(BatchThematicIdeasGenerationJob())

        val published = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
        assertThat(published).hasSize(1)
        val job = published.single().job
        assertThat(job.retailerToken()).isEqualTo(retailer.token)
        assertThat(job.generationData.preSignUpActivities).containsExactly(v1Activity.copy(type = SIGNUP))
        assertThat(job.generationData.preSignUpActivitiesV2).isEqualTo(v2Activities)
        assertThat(job.generationData.isSignupGeneration).isFalse()
    }

    @Test
    fun `publishes ordered products newest first, including pending, within the 90-day lookback`() {
        val retailer = createF30dRetailer()
        val pendingProductToken = createOrderItem(
            retailer.token,
            OrderItem.State.WAITING_ON_ORDER,
            clock.currentDateTime(),
        )
        val shippedProductToken = createOrderItem(
            retailer.token,
            OrderItem.State.SHIPPED,
            clock.currentDateTime().minusHours(1),
        )
        createOrderItem(retailer.token, OrderItem.State.SHIPPED, clock.currentDateTime().minusDays(91))

        handler.handle(BatchThematicIdeasGenerationJob())

        val generationData = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
            .single().job.generationData
        assertThat(generationData.recentOrderedProductTokens)
            .containsExactly(pendingProductToken.id, shippedProductToken.id)
    }

    @Test
    fun `does not publish anything when the kill switch is off`() {
        val retailer = createF30dRetailer()
        markActive(retailer.token, clock.currentDateTime().minusHours(1))
        settingsMutator.writeSingleValue(ENABLE_THEMATIC_IDEAS_GENERATION_FOR_RETAILER, false)

        handler.handle(BatchThematicIdeasGenerationJob())

        assertThat(jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()).isEmpty()
    }

    @Test
    fun `excludes a retailer that is active but meets none of the eligibility criteria`() {
        val retailer = testSetupHelper.createRetailer(
            firstOrderAt = clock.currentDateTime().minusDays(31),
            lastOrderAt = clock.currentDateTime().minusDays(31),
        )
        markActive(retailer.token, clock.currentDateTime().minusHours(1))

        handler.handle(BatchThematicIdeasGenerationJob())

        assertThat(jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()).isEmpty()
    }

    @Test
    fun `excludes a retailer who has never ordered and is not opening soon`() {
        val retailer = testSetupHelper.createRetailer(firstOrderAt = null)
        markActive(retailer.token, clock.currentDateTime().minusHours(1))

        handler.handle(BatchThematicIdeasGenerationJob())

        assertThat(jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()).isEmpty()
    }

    @Test
    fun `publishes a job for an opening-soon retailer who has never ordered`() {
        val retailer = testSetupHelper.createRetailer(firstOrderAt = null, reportedCreationTime = OPENING_SOON)
        markActive(retailer.token, clock.currentDateTime().minusHours(1))

        handler.handle(BatchThematicIdeasGenerationJob())

        val published = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
        assertThat(published).hasSize(1)
        assertThat(published.single().job.retailerToken()).isEqualTo(retailer.token)
    }

    @Test
    fun `publishes a job for an F30D retailer active in the last 24 hours`() {
        val retailer = createF30dRetailer()
        markActive(retailer.token, clock.currentDateTime().minusHours(1))

        handler.handle(BatchThematicIdeasGenerationJob())

        val published = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
        assertThat(published).hasSize(1)
        assertThat(published.single().job.retailerToken()).isEqualTo(retailer.token)
    }

    @Test
    fun `publishes a job for a retailer active via a brand visit only`() {
        val retailer = createF30dRetailer()
        testSetupHelper.createRetailerBrandVisit(
            retailerToken = retailer.token,
            brandToken = Token.generate<BRAND>(),
            visitedAt = clock.currentDateTime().minusHours(1),
        )

        handler.handle(BatchThematicIdeasGenerationJob())

        val published = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
        assertThat(published).hasSize(1)
        assertThat(published.single().job.retailerToken()).isEqualTo(retailer.token)
    }

    @Test
    fun `publishes a job for a retailer active via a purchase only`() {
        val retailer = createF30dRetailer()
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailer.token,
            brandToken = Token.generate<BRAND>(),
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            state = OrderItem.State.SHIPPED,
            now = clock.currentDateTime().minusHours(1),
        )

        handler.handle(BatchThematicIdeasGenerationJob())

        val published = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
        assertThat(published).hasSize(1)
        assertThat(published.single().job.retailerToken()).isEqualTo(retailer.token)
    }

    @Test
    fun `publishes a job for an opening-soon retailer active in the last 24 hours`() {
        val retailer = testSetupHelper.createRetailer(
            firstOrderAt = clock.currentDateTime().minusDays(31),
            lastOrderAt = clock.currentDateTime().minusDays(31),
            reportedCreationTime = OPENING_SOON,
        )
        markActive(retailer.token, clock.currentDateTime().minusHours(1))

        handler.handle(BatchThematicIdeasGenerationJob())

        val published = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
        assertThat(published).hasSize(1)
        assertThat(published.single().job.retailerToken()).isEqualTo(retailer.token)
    }

    @Test
    fun `publishes a job with the opening-soon fields for an opening-soon retailer`() {
        val retailer = testSetupHelper.createRetailer(
            firstOrderAt = clock.currentDateTime().minusDays(31),
            lastOrderAt = clock.currentDateTime().minusDays(31),
            reportedCreationTime = OPENING_SOON,
        )
        markActive(retailer.token, clock.currentDateTime().minusHours(1))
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

        handler.handle(BatchThematicIdeasGenerationJob())

        val published = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
        assertThat(published).hasSize(1)
        val generationData = published.single().job.generationData
        assertThat(generationData.styleQuizStoreType).isNull()
        assertThat(generationData.googleStoreType).isEqualTo("Clothing store")
        assertThat(generationData.country).isEqualTo("GBR")
        assertThat(generationData.openingDate).isEqualTo(DateTime(2026, 6, 1, 0, 0).millis)
        assertThat(generationData.signupStoreDescription).isEqualTo("A cozy neighborhood boutique.")
    }

    @Test
    fun `populates profile fields but not the opening date for an F30D retailer`() {
        val retailer = createF30dRetailer()
        markActive(retailer.token, clock.currentDateTime().minusHours(1))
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

        handler.handle(BatchThematicIdeasGenerationJob())

        val published = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
        assertThat(published).hasSize(1)
        val generationData = published.single().job.generationData
        assertThat(generationData.styleQuizStoreType).isNull()
        assertThat(generationData.googleStoreType).isEqualTo("Clothing store")
        assertThat(generationData.country).isEqualTo("GBR")
        assertThat(generationData.openingDate).isNull()
        assertThat(generationData.signupStoreDescription).isEqualTo("A cozy neighborhood boutique.")
    }

    @Test
    fun `excludes an opening-soon retailer who signed up more than 4 months ago`() {
        val retailer = testSetupHelper.createRetailer(
            firstOrderAt = clock.currentDateTime().minusDays(31),
            lastOrderAt = clock.currentDateTime().minusDays(31),
            reportedCreationTime = OPENING_SOON,
            createdAt = clock.currentDateTime().minusMonths(5),
        )
        markActive(retailer.token, clock.currentDateTime().minusHours(1))

        handler.handle(BatchThematicIdeasGenerationJob())

        assertThat(jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()).isEmpty()
    }

    @Test
    fun `excludes an eligible retailer created before the minimum retailer creation time`() {
        val oldRetailer = testSetupHelper.createRetailer(
            firstOrderAt = clock.currentDateTime().minusDays(15),
            lastOrderAt = clock.currentDateTime().minusDays(15),
            createdAt = clock.currentDateTime().minusDays(1),
        )
        markActive(oldRetailer.token, clock.currentDateTime().minusHours(1))
        val newRetailer = testSetupHelper.createRetailer(
            firstOrderAt = clock.currentDateTime().minusDays(15),
            lastOrderAt = clock.currentDateTime().minusDays(15),
            createdAt = clock.currentDateTime(),
        )
        markActive(newRetailer.token, clock.currentDateTime().minusHours(1))
        settingsMutator.writeSingleValue(THEMATIC_IDEAS_MIN_RETAILER_CREATED_AT_MILLIS, clock.currentTimeMillis())

        handler.handle(BatchThematicIdeasGenerationJob())

        assertThat(jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>().map { it.job.retailerToken() })
            .containsExactly(newRetailer.token)
    }

    @Test
    fun `chunk size is driven by the configuration setting`() {
        settingsMutator.writeSingleValue(BATCH_THEMATIC_IDEAS_GENERATION_CHUNK_SIZE, 1)
        val firstRetailer = createF30dRetailer()
        markActive(firstRetailer.token, clock.currentDateTime().minusHours(1))
        val secondRetailer = createF30dRetailer()
        markActive(secondRetailer.token, clock.currentDateTime().minusHours(1))

        handler.handle(BatchThematicIdeasGenerationJob())

        val publishAtTimes = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
            .mapToSet { it.publishAt }
        assertThat(publishAtTimes).hasSize(2)
    }

    @Test
    fun `excludes a retailer eligible by criteria but not active in the last 24 hours`() {
        val retailer = createF30dRetailer()
        markActive(retailer.token, clock.currentDateTime().minusHours(25))

        handler.handle(BatchThematicIdeasGenerationJob())

        assertThat(jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()).isEmpty()
    }

    @Test
    fun `eligible retailers within the same chunk share the same publishAt`() {
        val firstRetailer = createF30dRetailer()
        markActive(firstRetailer.token, clock.currentDateTime().minusHours(1))
        val secondRetailer = createF30dRetailer()
        markActive(secondRetailer.token, clock.currentDateTime().minusHours(1))

        handler.handle(BatchThematicIdeasGenerationJob())

        val publishAtTimes = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
            .mapToSet { it.publishAt }
        assertThat(publishAtTimes).hasSize(1)
    }

    @Test
    fun `publishes a job with empty activity lists when there is no pre-signup activity data`() {
        val retailer = createF30dRetailer()
        markActive(retailer.token, clock.currentDateTime().minusHours(1))

        handler.handle(BatchThematicIdeasGenerationJob())

        val published = jobPublisher.getDelayedJobsByType<GenerateRetailerThematicIdeasJob>()
        assertThat(published).hasSize(1)
        val job = published.single().job
        assertThat(job.generationData.preSignUpActivities).isEmpty()
        assertThat(job.generationData.preSignUpActivitiesV2).isEmpty()
    }

    private fun createF30dRetailer(): RetailerEvent = testSetupHelper.createRetailer(
        firstOrderAt = clock.currentDateTime().minusDays(15),
        lastOrderAt = clock.currentDateTime().minusDays(15),
    )

    private fun createOrderItem(
        retailerToken: Token<RETAILER>,
        state: OrderItem.State,
        createdAt: DateTime,
    ): Token<PRODUCT> {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailerToken,
            brandToken = Token.generate<BRAND>(),
            productToken = productToken,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            state = state,
            now = createdAt,
        )
        return productToken
    }

    private fun markActive(retailerToken: Token<RETAILER>, lastPerformedAt: DateTime) {
        testSetupHelper.createRetailerProductVisitData(
            retailerToken = retailerToken,
            productToken = Token.generate<PRODUCT>(),
            lastPerformedAt = lastPerformedAt,
        )
    }
}
