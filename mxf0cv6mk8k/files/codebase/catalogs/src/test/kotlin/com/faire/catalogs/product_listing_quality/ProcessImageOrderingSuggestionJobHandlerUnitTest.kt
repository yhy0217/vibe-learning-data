package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.product_listing_quality.jobs.ProcessImageOrderingSuggestionJob
import com.faire.catalogs.product_listing_quality.service.ImageOrderingSuggestionManager
import com.faire.catalogs.product_listing_quality.service.ImageOrderingSuggestionManager.Outcome
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_listing_quality.ImageOrderingModelVersion
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ProcessImageOrderingSuggestionJobHandlerUnitTest {
    private val manager = mockk<ImageOrderingSuggestionManager>()
    private val handler = ProcessImageOrderingSuggestionJobHandler(manager)

    @Test
    fun `aborts a job with a missing or unknown model version`() {
        val result = handler.handle(buildJob(modelVersion = null))

        assertThat(result.state).isEqualTo(RunState.ABORTED)
        assertThat(result.message).isEqualTo("Missing or unknown model version")
    }

    @Test
    fun `aborts a model version other than IMAGE_ORDERING_LIFESTYLE_V1`() {
        val result = handler.handle(buildJob(ImageOrderingModelVersion.SIP_V1))

        assertThat(result.state).isEqualTo(RunState.ABORTED)
        assertThat(result.message).isEqualTo("Model version SIP_V1 is not supported")
    }

    @Test
    fun `applies the tags for IMAGE_ORDERING_LIFESTYLE_V1`() {
        every {
            manager.applyTags(
                productToken = any(),
                imageTokensByPosition = any(),
                modelVersion = ImageOrderingModelVersion.IMAGE_ORDERING_LIFESTYLE_V1,
            )
        } returns Outcome.Applied

        val result = handler.handle(buildJob(ImageOrderingModelVersion.IMAGE_ORDERING_LIFESTYLE_V1))

        assertThat(result.state).isEqualTo(RunState.DONE)
    }

    private fun buildJob(modelVersion: ImageOrderingModelVersion?): ProcessImageOrderingSuggestionJob {
        return ProcessImageOrderingSuggestionJob(
            productToken = Token.generate<PRODUCT>().id,
            secondImageToken = Token.generate<IMAGE>().id,
            thirdImageToken = Token.generate<IMAGE>().id,
            fourthImageToken = Token.generate<IMAGE>().id,
            modelVersion = modelVersion,
        )
    }
}
