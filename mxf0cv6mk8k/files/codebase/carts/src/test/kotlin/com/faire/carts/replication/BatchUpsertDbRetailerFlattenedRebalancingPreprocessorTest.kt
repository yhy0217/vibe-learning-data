package com.faire.carts.replication

import com.faire.carts.replication.BatchUpsertDbRetailerFlattenedJobHandler.RebalancingPreprocessor
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.CART)
internal class BatchUpsertDbRetailerFlattenedRebalancingPreprocessorTest {
    private val preprocessor = RebalancingPreprocessor()

    @Test
    fun `overlapping token sets collapse into a single deduped job`() {
        val sharedToken = Token.generate<RETAILER>()
        val firstToken = Token.generate<RETAILER>()
        val secondToken = Token.generate<RETAILER>()

        val jobs = preprocessor.prepublish(
            listOf(
                pendingJob(sharedToken, firstToken),
                pendingJob(sharedToken, secondToken),
            ),
        )

        assertThat(jobs.map { it.job.retailerTokens })
            .containsExactly(setOf(sharedToken, firstToken, secondToken))
    }

    @Test
    fun `tokens are split into jobs of at most the maximum batch size`() {
        val retailerTokens = List(120) { Token.generate<RETAILER>() }

        val jobs = preprocessor.prepublish(listOf(pendingJob(*retailerTokens.toTypedArray())))

        assertThat(jobs.map { it.job.retailerTokens.size }).containsExactly(50, 50, 20)
        assertThat(jobs.flatMap { it.job.retailerTokens }).containsExactlyElementsOf(retailerTokens)
    }

    @Test
    fun `no jobs are published when there is nothing to upsert`() {
        assertThat(preprocessor.prepublish(listOf(pendingJob()))).isEmpty()
    }

    private fun pendingJob(
        vararg retailerTokens: Token<RETAILER>,
    ): JobWithDelay<BatchUpsertDbRetailerFlattenedJob> {
        return JobWithDelay(BatchUpsertDbRetailerFlattenedJob(retailerTokens.toSet()), Duration.ZERO)
    }
}
