package com.faire.catalogs.images

import com.faire.catalogs.images.events.ImageEventConsumer
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.InternalImageClient
import com.faire.images.toImageEvent
import com.faire.proto.data.Image
import com.faire.retailers.internal_service.UpdateImagesRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class UpdateImagesJob(
    val updates: List<Update>,
) : MqJob {
    data class Update(
        val imageToken: Token<IMAGE>,
        val sequenceNumber: Long,
        val tags: Set<String>,
        val type: Image.Type?,
    )
}

@Singleton
@TagProductArea(ProductArea.PRODUCT_IMAGE_MANAGEMENT)
internal class UpdateImagesJobHandler @Inject constructor(
    private val internalImageClient: InternalImageClient,
    private val imageEventConsumer: ImageEventConsumer,
) : JobHandler<UpdateImagesJob> {
    override fun handle(job: UpdateImagesJob): JobRun {
        val results = internalImageClient.updateImages(
            job.updates.map { update ->
                UpdateImagesRequest.ImageUpdate(
                    token = update.imageToken.id,
                    sequence = update.sequenceNumber,
                    type = update.type,
                    tags = update.tags.toList(),
                )
            },
        )

        imageEventConsumer.consumeBatch(
            results.map { it.toImageEvent() },
        )
        return JobRun.done()
    }
}
