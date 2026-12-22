package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkLeaseScaling.Decision
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkLeaseScalingTest {
    @Test
    fun `no change when desired equals current`() {
        assertThat(PostTransactionWorkLeaseScaling.resolve(current = 4, desired = 4, claimBuckets = 8))
            .isEqualTo(Decision.NoChange)
    }

    @Test
    fun `resizes to a valid larger count`() {
        assertThat(PostTransactionWorkLeaseScaling.resolve(current = 2, desired = 4, claimBuckets = 8))
            .isEqualTo(Decision.Resize(4))
    }

    @Test
    fun `resizes to a valid smaller count`() {
        assertThat(PostTransactionWorkLeaseScaling.resolve(current = 4, desired = 1, claimBuckets = 8))
            .isEqualTo(Decision.Resize(1))
    }

    @Test
    fun `resizes when desired equals claim buckets`() {
        assertThat(PostTransactionWorkLeaseScaling.resolve(current = 2, desired = 8, claimBuckets = 8))
            .isEqualTo(Decision.Resize(8))
    }

    @Test
    fun `rejects a count greater than claim buckets`() {
        assertThat(PostTransactionWorkLeaseScaling.resolve(current = 2, desired = 9, claimBuckets = 8))
            .isInstanceOf(Decision.Reject::class.java)
    }

    @Test
    fun `rejects a non-positive count`() {
        assertThat(PostTransactionWorkLeaseScaling.resolve(current = 2, desired = 0, claimBuckets = 8))
            .isInstanceOf(Decision.Reject::class.java)
        assertThat(PostTransactionWorkLeaseScaling.resolve(current = 2, desired = -1, claimBuckets = 8))
            .isInstanceOf(Decision.Reject::class.java)
    }

    @Test
    fun `clampToValid keeps a value already in range`() {
        assertThat(PostTransactionWorkLeaseScaling.clampToValid(claimLeases = 4, claimBuckets = 8))
            .isEqualTo(4)
    }

    @Test
    fun `clampToValid raises a non-positive value to one`() {
        assertThat(PostTransactionWorkLeaseScaling.clampToValid(claimLeases = 0, claimBuckets = 8))
            .isEqualTo(1)
        assertThat(PostTransactionWorkLeaseScaling.clampToValid(claimLeases = -3, claimBuckets = 8))
            .isEqualTo(1)
    }

    @Test
    fun `clampToValid caps a value greater than claim buckets`() {
        assertThat(PostTransactionWorkLeaseScaling.clampToValid(claimLeases = 12, claimBuckets = 8))
            .isEqualTo(8)
    }
}
