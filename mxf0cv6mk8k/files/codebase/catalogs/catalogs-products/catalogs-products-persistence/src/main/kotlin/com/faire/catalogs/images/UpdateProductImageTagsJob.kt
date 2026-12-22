package com.faire.catalogs.images

import com.faire.catalogs.brand.shop_preferences.service.DefaultProductImageTagFetcher
import com.faire.catalogs.images.service.CatalogsImageFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageUpdater
import com.faire.persistence.DbImageEntity
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductImageTags
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * This job updates image tags for all of a brand's product and option images.  It is usually done in response to a
 * change in the brand's ShopPreferences.defaultImageTags.
 */
data class UpdateProductImageTagsJob(
    val brandToken: Token<BRAND>,
    val addTag: String?,
    val removeTag: String?,
) : MqJob {
    init {
        check(!addTag.isNullOrBlank() || !removeTag.isNullOrBlank())
    }
}

private const val PAGE_SIZE = 25

@Singleton
@TagProductArea(ProductArea.PRODUCT_IMAGE_MANAGEMENT)
internal class UpdateProductImageTagsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val imageFetcher: CatalogsImageFetcher,
    private val imageUpdater: ImageUpdater,
    private val defaultProductImageTagFetcher: DefaultProductImageTagFetcher,
) : JobHandler<UpdateProductImageTagsJob> {
    override fun handle(job: UpdateProductImageTagsJob): JobRun {
        if (defaultProductImageTagFetcher.getDefaultProductImageTag(job.brandToken) != job.addTag) {
            return JobRun.skip("Job is stale, new image tag has been added since job was enqueued")
        }

        val imageTokens = transactor.callPrimaryReadOnly { session ->
            imageFetcher.getProductAndOptionImageTokensForBrand(session, job.brandToken)
        }

        for (tokens in imageTokens.chunked(PAGE_SIZE)) {
            transactor.callPrimary { session ->
                updateImageTags(session, imageFetcher.findByTokens(session, tokens), job.addTag, job.removeTag)
            }
        }

        return JobRun.done()
    }

    private fun updateImageTags(
        session: WriteSession,
        images: Collection<DbImageEntity>,
        addTag: String?,
        removeTag: String?,
    ) {
        for (image in images) {
            val tags = if (addTag != null) {
                // Only grab image-related tags if tag being added is one as well
                val allImageRelatedTags = if (ProductImageTags.ALL_IMAGE_TAGS.contains(addTag)) {
                    image.tags.intersect(ProductImageTags.ALL_IMAGE_TAGS)
                } else {
                    setOf()
                }

                // If the image is already tagged with an image adjustment and the new tag also adjusts the image,
                // need to clean up the previous image adjustment tags before adding the new one
                image.tags - allImageRelatedTags + addTag
            } else {
                setOf()
            }
            imageUpdater.setTags(session, image, tags - setOfNotNull(removeTag))
        }
    }
}
