package com.faire.catalogs.post_transaction_work

import com.faire.api.isIllegalArgumentException
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkShardSpaceTest {
    @Test
    fun `default claimBuckets matches design doc value`() {
        assertThat(PostTransactionWorkShardSpace.DEFAULT_CLAIM_BUCKETS).isEqualTo(256)
        assertThat(PostTransactionWorkShardSpace().claimBuckets).isEqualTo(256)
    }

    @Test
    fun `claimBuckets must be positive`() {
        assertThatThrownBy { PostTransactionWorkShardSpace(claimBuckets = 0) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("claimBuckets must be positive")
    }

    @Test
    fun `bucketForSubject is deterministic and within range`() {
        val shardSpace = PostTransactionWorkShardSpace(claimBuckets = 4)

        assertThat(shardSpace.bucketForSubject("product_token_123"))
            .isEqualTo(shardSpace.bucketForSubject("product_token_123"))

        val buckets = (1..100).mapToSet { shardSpace.bucketForSubject("subject_$it") }
        assertThat(buckets).allMatch { it in 0L until 4L }
    }

    @Test
    fun `bucketsForLease returns every bucket where bucket mod claimLeases equals leaseIndex`() {
        val buckets = PostTransactionWorkShardSpace(claimBuckets = 8).bucketsForLease(
            leaseIndex = 1,
            claimLeases = 4,
        )
        assertThat(buckets).containsExactly(1L, 5L)
    }

    @Test
    fun `bucketsForLease with claimBuckets equal to claimLeases assigns one bucket per lease`() {
        val buckets = PostTransactionWorkShardSpace(claimBuckets = 4).bucketsForLease(
            leaseIndex = 2,
            claimLeases = 4,
        )
        assertThat(buckets).containsExactly(2L)
    }

    @Test
    fun `bucketsForLease covers all buckets across all leases`() {
        val claimBuckets = 10
        val claimLeases = 3
        val shardSpace = PostTransactionWorkShardSpace(claimBuckets = claimBuckets)
        val allBuckets = (0 until claimLeases).flatMap { leaseIndex ->
            shardSpace.bucketsForLease(leaseIndex, claimLeases)
        }.sorted()
        assertThat(allBuckets).containsExactlyElementsOf((0L until claimBuckets).toList())
    }

    @Test
    fun `bucketsForLease rejects out-of-range lease index`() {
        assertThatThrownBy {
            PostTransactionWorkShardSpace(claimBuckets = 8).bucketsForLease(
                leaseIndex = 4,
                claimLeases = 4,
            )
        }
            .isIllegalArgumentException("leaseIndex (4) must be in 0 until claimLeases (4)")
    }

    @Test
    fun `bucketsForLease assigns no bucket twice across leases`() {
        val claimBuckets = 12
        val claimLeases = 5
        val shardSpace = PostTransactionWorkShardSpace(claimBuckets = claimBuckets)
        val allBuckets = (0 until claimLeases).flatMap { leaseIndex ->
            shardSpace.bucketsForLease(leaseIndex, claimLeases)
        }
        assertThat(allBuckets).doesNotHaveDuplicates()
    }
}
