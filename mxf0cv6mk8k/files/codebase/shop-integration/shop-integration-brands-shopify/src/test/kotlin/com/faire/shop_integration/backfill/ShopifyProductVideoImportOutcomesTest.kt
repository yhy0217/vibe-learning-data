package com.faire.shop_integration.backfill

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.VIDEOS)
internal class ShopifyProductVideoImportOutcomesTest {
    @Test
    fun `maps every rejection reason to the outcome of the same name`() {
        ShopifyProductVideoSelector.RejectionReason.entries.forEach { reason ->
            assertThat(reason.toOutcome().name).isEqualTo(reason.name)
        }
    }

    @Test
    fun `counts external video products separately from missing hosted videos`() {
        val counter = VideoImportOutcomeCounter()

        counter.add(ShopifyProductVideoSelector.RejectionReason.EXTERNAL_VIDEO.toOutcome())
        counter.add(ShopifyProductVideoSelector.RejectionReason.EXTERNAL_VIDEO.toOutcome())
        counter.add(ShopifyProductVideoSelector.RejectionReason.NO_READY_HOSTED_VIDEO.toOutcome())

        assertThat(counter.toLogMetadata()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "outcome.EXTERNAL_VIDEO" to 2,
                "outcome.NO_READY_HOSTED_VIDEO" to 1,
            ),
        )
    }
}
