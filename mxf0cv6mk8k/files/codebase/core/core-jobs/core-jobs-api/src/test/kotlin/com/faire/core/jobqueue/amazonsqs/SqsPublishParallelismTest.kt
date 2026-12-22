package com.faire.core.jobqueue.amazonsqs

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture

private const val OUTER_PARALLELISM = 8
private const val INNER_PARALLELISM = 3

@TagProductArea(ProductArea.JOBS)
internal class SqsPublishParallelismTest {
    @Test
    fun `requests sequential sends when no override is active`() {
        assertThat(SqsPublishParallelism.requestedMaxParallelBatches()).isEqualTo(1)
    }

    @Test
    fun `override is visible inside the block and restored afterwards`() {
        val requestedInside = SqsPublishParallelism.withMaxParallelBatches(OUTER_PARALLELISM) {
            SqsPublishParallelism.requestedMaxParallelBatches()
        }

        assertThat(requestedInside).isEqualTo(OUTER_PARALLELISM)
        assertThat(SqsPublishParallelism.requestedMaxParallelBatches()).isEqualTo(1)
    }

    @Test
    fun `block result is returned`() {
        val result = SqsPublishParallelism.withMaxParallelBatches(OUTER_PARALLELISM) { "result" }

        assertThat(result).isEqualTo("result")
    }

    @Test
    fun `override is restored when the block throws`() {
        assertThatThrownBy {
            SqsPublishParallelism.withMaxParallelBatches(OUTER_PARALLELISM) {
                error("block failed")
            }
        }.hasMessage("block failed")

        assertThat(SqsPublishParallelism.requestedMaxParallelBatches()).isEqualTo(1)
    }

    @Test
    fun `nested overrides restore the enclosing override`() {
        SqsPublishParallelism.withMaxParallelBatches(OUTER_PARALLELISM) {
            val requestedInNested = SqsPublishParallelism.withMaxParallelBatches(INNER_PARALLELISM) {
                SqsPublishParallelism.requestedMaxParallelBatches()
            }
            assertThat(requestedInNested).isEqualTo(INNER_PARALLELISM)
            assertThat(SqsPublishParallelism.requestedMaxParallelBatches()).isEqualTo(OUTER_PARALLELISM)

            assertThatThrownBy {
                SqsPublishParallelism.withMaxParallelBatches(INNER_PARALLELISM) { error("nested failed") }
            }.hasMessage("nested failed")
            assertThat(SqsPublishParallelism.requestedMaxParallelBatches()).isEqualTo(OUTER_PARALLELISM)
        }

        assertThat(SqsPublishParallelism.requestedMaxParallelBatches()).isEqualTo(1)
    }

    @Test
    fun `override does not leak to other threads`() {
        val requestedOnOtherThread = SqsPublishParallelism.withMaxParallelBatches(OUTER_PARALLELISM) {
            CompletableFuture.supplyAsync { SqsPublishParallelism.requestedMaxParallelBatches() }.get()
        }

        assertThat(requestedOnOtherThread).isEqualTo(1)
    }

    @Test
    fun `rejects fewer than one parallel batch`() {
        assertThatThrownBy {
            SqsPublishParallelism.withMaxParallelBatches(0) { "unused" }
        }.hasMessage("maxParallelBatches must be at least 1 but was 0")

        assertThat(SqsPublishParallelism.requestedMaxParallelBatches()).isEqualTo(1)
    }
}
