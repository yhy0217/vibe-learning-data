package com.faire.carts.issues

import com.faire.carts.metrics.CartItemIssueMetricAttribution
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.CART)
internal class CartItemIssueAttributionTest {
    private val price = CartItemIssueOrigin(
        CartItemIssueTriggerSource.PRICE,
        CartItemIssueLookupScope.WIDENED_OPEN_SIZING_PRODUCT,
    )
    private val inventory = CartItemIssueOrigin(
        CartItemIssueTriggerSource.INVENTORY,
        CartItemIssueLookupScope.DIRECT_OPTION,
    )
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `mixed attribution partitions counts across original events`() {
        val beforeRetry = CartItemIssueAttribution.combine(
            listOf(CartItemIssueAttribution(price, 1.0), CartItemIssueAttribution(inventory, 1.0)),
        )
        val attribution = CartItemIssueMetricAttribution(beforeRetry + CartItemIssueAttribution(price, 1.0))
        val shares = mutableMapOf<CartItemIssueOrigin, Double>()
        val batchSources = mutableSetOf<CartItemIssueTriggerSource>()

        attribution.forEachShare(2.0) { origin, batchSource, share ->
            shares[origin] = share
            batchSources += batchSource
        }

        assertThat(shares)
            .containsEntry(price, 4.0 / 3)
            .containsEntry(inventory, 2.0 / 3)
            .hasSize(2)
        assertThat(batchSources).containsExactly(CartItemIssueTriggerSource.MIXED)
    }

    @Test
    fun `identify dedup keeps legacy keys and does not discard sources`() {
        val otherJob = IdentifyStaleCartItemsJob(productOptionToken = productOptionToken)
        val priceJob = otherJob.copy(triggerSource = CartItemIssueTriggerSource.PRICE)
        val legacyInventoryJob = otherJob.copy(ignoreStalenessCheck = true)
        val jobs = listOf(otherJob, priceJob, priceJob, legacyInventoryJob).map { JobWithDelay(it, Duration.ZERO) }

        val processedJobs = IdentifyStaleCartItemsJobPreprocessor().prepublish(jobs).map { it.job }

        assertThat(processedJobs).hasSize(2)
        assertThat(processedJobs.first().triggerSourceCounts)
            .containsEntry(CartItemIssueTriggerSource.PRICE, 2)
            .containsEntry(CartItemIssueTriggerSource.OTHER, 1)
            .hasSize(2)
        assertThat(processedJobs.last().sourceCounts()).containsOnlyKeys(CartItemIssueTriggerSource.INVENTORY)
    }
}
