package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class RemoveSalesChannelChunkJobSchedulerTest {
    private val expectedPosLinkToken = Token.generate<RETAILER_POS_LINK>()
    private val expectedSalesChannelPublicationId = "gid://shopify/Publication/123456789101"

    @Test
    fun `returns no jobs when there are no applicable external ids`() {
        val jobs = RemoveSalesChannelChunkJobScheduler.plan(
            applicableExternalIds = setOf(),
            releaseStatusBucket = ReleaseStatusBucket.EXISTING_INTEGRATIONS,
            legacyChunkSize = 2,
            posLinkToken = expectedPosLinkToken,
            salesChannelPublicationId = expectedSalesChannelPublicationId,
            isScheduledSalesChannelRemoval = false,
        )

        assertThat(jobs).isEmpty()
    }

    @Test
    fun `chunks all external ids into a single undelayed job when under the default chunk size`() {
        val jobs = RemoveSalesChannelChunkJobScheduler.plan(
            applicableExternalIds = setOf("3", "1", "2"),
            releaseStatusBucket = ReleaseStatusBucket.EXISTING_INTEGRATIONS,
            legacyChunkSize = 2,
            posLinkToken = expectedPosLinkToken,
            salesChannelPublicationId = expectedSalesChannelPublicationId,
            isScheduledSalesChannelRemoval = false,
        )

        assertThat(jobs).hasSize(1)
        with(jobs.single()) {
            assertThat(job.posProductExternalIds).containsExactlyInAnyOrder("1", "2", "3")
            assertThat(delay).isEqualTo(Duration.ZERO)
        }
    }

    @Test
    fun `splits external ids into chunks of the default size for non-legacy integrations`() {
        val jobs = RemoveSalesChannelChunkJobScheduler.plan(
            applicableExternalIds = (1..45).mapToSet { it.toString() },
            releaseStatusBucket = ReleaseStatusBucket.EXISTING_HIGH_RISK_INTEGRATIONS,
            legacyChunkSize = 2,
            posLinkToken = expectedPosLinkToken,
            salesChannelPublicationId = expectedSalesChannelPublicationId,
            isScheduledSalesChannelRemoval = false,
        )

        assertThat(jobs.map { it.job.posProductExternalIds.size }).containsExactly(20, 20, 5)
        assertThat(jobs.map { it.delay }).containsExactly(Duration.ZERO, Duration.ofSeconds(2), Duration.ofSeconds(4))
    }

    @Test
    fun `uses the legacy chunk size and delays the first job by 10 seconds for legacy high risk integrations`() {
        val jobs = RemoveSalesChannelChunkJobScheduler.plan(
            applicableExternalIds = setOf("1", "2", "3", "4", "5"),
            releaseStatusBucket = ReleaseStatusBucket.LEGACY_HIGH_RISK_INTEGRATIONS,
            legacyChunkSize = 2,
            posLinkToken = expectedPosLinkToken,
            salesChannelPublicationId = expectedSalesChannelPublicationId,
            isScheduledSalesChannelRemoval = false,
        )

        assertThat(jobs.map { it.job.posProductExternalIds }).containsExactly(
            setOf("1", "2"),
            setOf("3", "4"),
            setOf("5"),
        )
        assertThat(jobs.map { it.delay }).containsExactly(
            Duration.ofSeconds(10),
            Duration.ofSeconds(12),
            Duration.ofSeconds(14),
        )
    }

    @Test
    fun `uses the legacy chunk size and delays the first job by 10 seconds for legacy low risk integrations`() {
        val jobs = RemoveSalesChannelChunkJobScheduler.plan(
            applicableExternalIds = setOf("1", "2", "3"),
            releaseStatusBucket = ReleaseStatusBucket.LEGACY_LOW_RISK_INTEGRATIONS,
            legacyChunkSize = 1,
            posLinkToken = expectedPosLinkToken,
            salesChannelPublicationId = expectedSalesChannelPublicationId,
            isScheduledSalesChannelRemoval = false,
        )

        assertThat(jobs.map { it.delay }).containsExactly(
            Duration.ofSeconds(10),
            Duration.ofSeconds(12),
            Duration.ofSeconds(14),
        )
    }

    @Test
    fun `sorts external ids before chunking so each job receives a deterministic slice`() {
        val jobs = RemoveSalesChannelChunkJobScheduler.plan(
            applicableExternalIds = setOf("30", "3", "100", "4"),
            releaseStatusBucket = ReleaseStatusBucket.LEGACY_HIGH_RISK_INTEGRATIONS,
            legacyChunkSize = 1,
            posLinkToken = expectedPosLinkToken,
            salesChannelPublicationId = expectedSalesChannelPublicationId,
            isScheduledSalesChannelRemoval = false,
        )

        // Natural (lexicographic) string ordering, not numeric: "100" < "3" < "30" < "4".
        assertThat(jobs.map { it.job.posProductExternalIds.single() }).containsExactly("100", "3", "30", "4")
    }

    @Test
    fun `propagates posLinkToken, salesChannelPublicationId and isScheduledSalesChannelRemoval to every job`() {
        val jobs = RemoveSalesChannelChunkJobScheduler.plan(
            applicableExternalIds = setOf("1", "2", "3"),
            releaseStatusBucket = ReleaseStatusBucket.LEGACY_HIGH_RISK_INTEGRATIONS,
            legacyChunkSize = 1,
            posLinkToken = expectedPosLinkToken,
            salesChannelPublicationId = expectedSalesChannelPublicationId,
            isScheduledSalesChannelRemoval = true,
        )

        assertThat(jobs).allSatisfy { jobWithDelay ->
            with(jobWithDelay.job) {
                assertThat(posLinkToken).isEqualTo(expectedPosLinkToken)
                assertThat(salesChannelPublicationId).isEqualTo(expectedSalesChannelPublicationId)
                assertThat(isScheduledSalesChannelRemoval).isTrue()
            }
        }
    }
}
