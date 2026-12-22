package com.faire.shipping.fulfillment.task

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.settings.FulfillmentSetting.FBF_TOKEN_REFRESH_THRESHOLD_DAYS
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.FulfillmentRefreshCredentialsJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.collections.filter

@TagProductArea(ProductArea.SHIPBOB)
internal class FulfillmentRefreshCredentialsTaskTest {
    private val jobPublisher = mockk<JobPublisher>()
    private val transactor = mockk<Transactor>()
    private val clock = mockk<Clock>()
    private val settings = mockk<Settings>()
    private lateinit var fulfillmentRefreshCredentialsTask: FulfillmentRefreshCredentialsTask

    private val jobsPublished = mutableListOf<FulfillmentRefreshCredentialsJob>()
    private lateinit var brandsToExpiresIn: List<Pair<Token<BRAND>, DateTime>>
    private lateinit var now: DateTime

    @BeforeEach
    fun setup() {
        every { settings.get(FBF_TOKEN_REFRESH_THRESHOLD_DAYS) } returns 10
        every { jobPublisher.publishInBatch(any<List<FulfillmentRefreshCredentialsJob>>()) } answers {
            jobsPublished.addAll(firstArg())
        }

        now = DateTime()
        every { clock.currentDateTime() } returns now

        // Setup the transactor to run the `block` with a mocked `Session`
        every { transactor.callReplicaReadOnly(any<KReadOnlySessionCall<Any>>()) } answers {
            val block = firstArg<KReadOnlySessionCall<Any>>()
            block.invoke(mockk(relaxed = true))
        }

        // Mock `FulfillmentCredentialsQueries` to return the data we configure in each test
        mockkObject(FulfillmentCredentialsQueries)
        every { FulfillmentCredentialsQueries.listCredentialsWithRefreshTokensExpiringBefore(any(), any()) } answers {
            val expirationThreshold = secondArg<DateTime>()
            brandsToExpiresIn.filter { (_, expiry) -> expiry.isBefore(expirationThreshold) }
                .map { (brandToken, _) -> brandToken to FulfillmentVendor.SHIPBOB }
        }

        fulfillmentRefreshCredentialsTask = FulfillmentRefreshCredentialsTask(
            jobPublisher = jobPublisher,
            transactor = transactor,
            clock = clock,
            settings = settings,
        )
    }

    @Test
    fun `task publishes jobs for credentials which will expire soon`() {
        // Given - Some brands with credentials expiring within and outside the threshold
        brandsToExpiresIn = listOf(
            Pair("b_getsjob1".toToken(), now.plusDays(5)),
            Pair("b_getsjob2".toToken(), now.plusDays(9)),
            Pair("b_nojob3".toToken(), now.plusDays(15)),
            Pair("b_nojob4".toToken(), now.plusDays(20)),
        )

        // When - The task is executed
        fulfillmentRefreshCredentialsTask.doWork()

        // Then - Jobs are published only for the brands with credentials expiring within the threshold
        assertThat(jobsPublished).hasSize(2)
        assertThat(jobsPublished.map { it.brandToken.id }).containsExactlyInAnyOrder("b_getsjob1", "b_getsjob2")
    }

    @Test
    fun `task respects the configured threshold for token expiration`() {
        // Given - Brands with credentials expiring at different times
        brandsToExpiresIn = listOf(
            Pair("b_getsjob1".toToken(), now.plusDays(6)),
            Pair("b_nojob2".toToken(), now.plusDays(8)),
        )

        // When - The task is executed with different thresholds configured
        every { settings.get(FBF_TOKEN_REFRESH_THRESHOLD_DAYS) } returns 10
        fulfillmentRefreshCredentialsTask.doWork()
        val defaultThresholdJobCount = jobsPublished.size

        jobsPublished.clear()
        every { settings.get(FBF_TOKEN_REFRESH_THRESHOLD_DAYS) } returns 7
        fulfillmentRefreshCredentialsTask.doWork()
        val newThresholdJobCount = jobsPublished.size

        // Then - The number of jobs published changes based on the threshold
        assertThat(defaultThresholdJobCount).isEqualTo(2)
        assertThat(newThresholdJobCount).isEqualTo(1)
    }
}
