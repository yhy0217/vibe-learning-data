package com.faire.carts.brand_cart_details

import com.faire.carts.CartSetting.MAX_BRAND_CART_DETAILS_RECOMPUTE_JOBS_PER_BATCH
import com.faire.carts.CartSetting.MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.getAllIfPresent
import com.faire.common.safeSubList
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.jobs.RunJobsSetter
import com.faire.misk.logging.TestLoggingMonitorModule
import com.faire.persistence.FakeMysqlModule
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.test.DefaultFaireTestModule
import com.faire.test.RunJobs
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.BeforeEachCallback

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class IdentifyEntitiesForBrandCartDetailsRecomputeJobHandlerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule(installGsonTypeAdaptersModule = true))
            install(TestJobPublisherModule())
            install(FakeMysqlModule)
            install(DefaultSettingsModule())
            install(TestLoggingMonitorModule())
            multibind<BeforeEachCallback>().to<RunJobsSetter>()

            install(
                AmazonSqsQueueConfig
                    .builder<FakeIdentifyEntitiesForBrandCartDetailsRecomputeJob>()
                    .queueName("identify-entities-brand-cart-details-recompute")
                    .handlerClass<FakeIdentifyEntitiesForBrandCartDetailsRecomputeJobHandler>()
                    .buildModule(),
            )
        }
    }

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var identifyEntitiesForBrandCartDetailsRecomputeJobHandler: FakeIdentifyEntitiesForBrandCartDetailsRecomputeJobHandler

    @BeforeEach
    fun setUp() {
        identifyEntitiesForBrandCartDetailsRecomputeJobHandler.brandCartTokensByBrandToken = mapOf()
    }

    @Test
    @RunJobs
    fun `handler publishes recompute jobs for all relevant brand carts`() {
        val brandTokens = List(2) { Token.generate<BRAND>() }
        val brandCartTokensByBrandToken = mapOf(
            brandTokens[0] to listOf(Token.generate<BRAND_CART>(), Token.generate<BRAND_CART>()),
            brandTokens[1] to listOf(Token.generate<BRAND_CART>()),
        )

        identifyEntitiesForBrandCartDetailsRecomputeJobHandler.brandCartTokensByBrandToken = brandCartTokensByBrandToken

        jobPublisher.publish(FakeIdentifyEntitiesForBrandCartDetailsRecomputeJob(brandTokens.toSet()))

        assertThat(jobPublisher.takePublishedJobs<SystemRecomputeBrandCartDetailsJob>().single().brandCartTokens)
            .containsExactlyInAnyOrderElementsOf(brandCartTokensByBrandToken.flatMap { it.value })

        // Confirm a pagination job is not published (tailed jobs cycle is terminated)
        assertThat(jobPublisher.publishedJobsCount<FakeIdentifyEntitiesForBrandCartDetailsRecomputeJob>()).isEqualTo(1)

        jobPublisher.publish(FakeIdentifyEntitiesForBrandCartDetailsRecomputeJob(setOf(brandTokens[0])))

        // Only brand carts for brands in the identify job are included in the recompute job
        assertThat(jobPublisher.takePublishedJobs<SystemRecomputeBrandCartDetailsJob>().single().brandCartTokens)
            .containsExactlyInAnyOrderElementsOf(brandCartTokensByBrandToken[brandTokens[0]])
    }

    @Test
    @RunJobs
    fun `brand carts are paginated`() {
        settingsMutator.writeSingleValue(MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB, 2)
        settingsMutator.writeSingleValue(MAX_BRAND_CART_DETAILS_RECOMPUTE_JOBS_PER_BATCH, 1)

        val brandToken = Token.generate<BRAND>()
        val brandCartTokens = List(2) { Token.generate<BRAND_CART>() }
        identifyEntitiesForBrandCartDetailsRecomputeJobHandler.brandCartTokensByBrandToken = mapOf(brandToken to brandCartTokens)

        jobPublisher.publish(FakeIdentifyEntitiesForBrandCartDetailsRecomputeJob(setOf(brandToken)))

        with(jobPublisher.takePublishedJobs<SystemRecomputeBrandCartDetailsJob>()) {
            assertThat(this).hasSize(1)
            assertThat(flatMap { it.brandCartTokens }).containsExactlyInAnyOrderElementsOf(brandCartTokens)
        }
        assertThat(jobPublisher.takePublishedJobs<FakeIdentifyEntitiesForBrandCartDetailsRecomputeJob>()).hasSize(1)

        val anotherBrandCartToken = Token.generate<BRAND_CART>()
        identifyEntitiesForBrandCartDetailsRecomputeJobHandler.brandCartTokensByBrandToken = mapOf(
            brandToken to brandCartTokens + anotherBrandCartToken,
        )

        jobPublisher.publish(FakeIdentifyEntitiesForBrandCartDetailsRecomputeJob(setOf(brandToken)))

        with(jobPublisher.takePublishedJobs<SystemRecomputeBrandCartDetailsJob>()) {
            assertThat(this).hasSize(2)
            assertThat(flatMap { it.brandCartTokens }).containsExactlyInAnyOrderElementsOf(brandCartTokens + anotherBrandCartToken)
        }
        assertThat(jobPublisher.takePublishedJobs<FakeIdentifyEntitiesForBrandCartDetailsRecomputeJob>()).hasSize(2)
    }

    @Test
    @RunJobs
    fun `job aborts if too many tokens are provided`() {
        settingsMutator.writeSingleValue(MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB, 1)

        val brandTokens = List(2) { Token.generate<BRAND>() }

        jobPublisher.publish(FakeIdentifyEntitiesForBrandCartDetailsRecomputeJob(brandTokens.toSet()))

        assertThat(TestErrorAppender.takeLastMessage())
            .contains("Received 2 tokens which exceeds the maximum of 1. Please chunk the tokens into batches before publishing.")
    }
}

private data class FakeIdentifyEntitiesForBrandCartDetailsRecomputeJob(
    override val entityTokens: Set<Token<BRAND>>,
    override val cursor: Token<BRAND_CART>? = null,
) : IdentifyEntitiesForBrandCartDetailsRecomputeJob<BRAND>

@Singleton
@TagProductArea(ProductArea.CART)
private class FakeIdentifyEntitiesForBrandCartDetailsRecomputeJobHandler @Inject constructor() :
    IdentifyEntitiesForBrandCartDetailsRecomputeJobHandler<BRAND>() {

    override val origin = BrandCartDetailsRecomputeOrigin.BRAND_LEVEL_CHANGE

    var brandCartTokensByBrandToken: Map<Token<BRAND>, List<Token<BRAND_CART>>> = mapOf()

    override fun getPaginatedBrandCartTokens(
        entityTokens: Set<Token<BRAND>>,
        startToken: Token<BRAND_CART>?,
        maxResults: Int,
    ): Set<Token<BRAND_CART>> {
        val brandCartTokens = brandCartTokensByBrandToken
            .getAllIfPresent(entityTokens)
            .values
            .asSequence()
            .flatten()
            .distinct()
            .sorted()
            .toList()

        if (brandCartTokens.isEmpty()) return setOf()
        if (startToken == null) return brandCartTokens.take(maxResults).toSet()

        val startIndex = brandCartTokens.indexOf(startToken)
        require(startIndex >= 0) { "startToken $startToken not found in brandCartTokens $brandCartTokens" }

        return brandCartTokens.safeSubList(startIndex, startIndex + maxResults).toSet()
    }

    override fun createNextJob(
        entityTokens: Set<Token<BRAND>>,
        cursor: Token<BRAND_CART>?,
    ): IdentifyEntitiesForBrandCartDetailsRecomputeJob<BRAND> {
        return FakeIdentifyEntitiesForBrandCartDetailsRecomputeJob(entityTokens, cursor)
    }
}
