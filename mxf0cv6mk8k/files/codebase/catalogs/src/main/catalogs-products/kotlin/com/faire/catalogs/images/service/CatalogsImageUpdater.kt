package com.faire.catalogs.images.service

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.images.UpdateImagesJob
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage.Companion.asServiceEntity
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.images.ImageUpdater
import com.faire.images.ImageUpdater.HumanIdentifierAndImages
import com.faire.images.ImageUrlValidator
import com.faire.localization.StringTranslator
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Used for updating images in catalogs service. The source of truth for images
 * is backend. To ensure that we have changes locally immediately we need to both
 * save the changes in catalogs and RPC via job to backend to make the same changes to the image.
 */
@Singleton
internal class CatalogsImageUpdater @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val imageUrlValidator: ImageUrlValidator,
    private val stringTranslator: StringTranslator,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
) : ImageUpdater {

    override fun updateInSession(
        session: WriteSession,
        displayableEntity: DbDisplayableEntity<out DbImageEntity>,
        images: List<Image>,
        ownerUserToken: Token<USER>?,
    ) {
        if (images.isEmpty()) {
            return
        }

        ImageUpdater.validateHeroImageCount(
            imagesWithIdentifiers = listOf(
                HumanIdentifierAndImages(
                    humanIdentifier = (displayableEntity as? DbExposedEntity<*>)?.token?.id ?: "Unknown",
                    images = images,
                ),
            ),
            catalogLocaleKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKeyForCurrentSession(),
            stringTranslator = stringTranslator,
        )

        val imageTokens = images.mapToSet { it.token!!.toToken<IMAGE>() }
        val dbImagesByToken = ImageQueries.findByTokens(session, imageTokens).associateBy { it.token }
        require(dbImagesByToken.size == imageTokens.size) {
            // If you get this, make sure you're running the API request through CatalogsImageResolver.
            "Images not created before calling CatalogsImageUpdater.update: ${imageTokens - dbImagesByToken.keys}"
        }
        val dbImages = mutableListOf<DbCatalogImage>()
        val imageUpdates = mutableListOf<UpdateImagesJob.Update>()

        for ((defaultSequence, image) in images.withIndex()) {
            val newSequence = image.sequence ?: defaultSequence.toLong()
            val existingImage = dbImagesByToken.getValue(image.token!!.toToken())
            val changeImage = existingImage.update(newSequence, image.tags.toSet(), image.type)
                || !imageUrlValidator.inFaireCdn(existingImage.url)
            if (changeImage) {
                imageUpdates += UpdateImagesJob.Update(
                    imageToken = existingImage.token,
                    sequenceNumber = existingImage.sequence!!,
                    tags = existingImage.tags,
                    type = existingImage.type,
                )
            }

            dbImages.add(existingImage)
        }

        // This is safe because on the catalogs service we only have DbCatalogImages.
        @Suppress("UNCHECKED_CAST")
        (displayableEntity as DbDisplayableEntity<DbCatalogImage>).setImages(dbImages)

        if (imageUpdates.isNotEmpty()) {
            jobPublisher.publish(UpdateImagesJob(imageUpdates))
        }
    }

    // TODO(FD-291555) - Update the tags directly through RPC call
    override fun setTags(session: WriteSession, dbImageEntity: DbImageEntity, tags: Set<String>) {
        if (dbImageEntity.tags == tags) {
            return
        }
        dbImageEntity.asServiceEntity()
        dbImageEntity.setImageTags(tags)
        session.update(dbImageEntity)

        publishUpdateJob(session, dbImageEntity)
    }

    override fun removeTag(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        tag: String,
    ) {
        dbImageEntity.asServiceEntity()
        dbImageEntity.removeTag(tag)
        session.update(dbImageEntity)

        publishUpdateJob(session, dbImageEntity)
    }

    internal fun removeTag(session: WriteSession, imageToken: Token<IMAGE>, tag: String) {
        val image = ImageQueries.findByToken(session, imageToken)
        image.removeTag(tag)
        publishUpdateJob(session, image)
    }

    override fun setType(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        type: Image.Type?,
    ) {
        dbImageEntity.asServiceEntity()
        dbImageEntity.setType(type)
        session.update(dbImageEntity)

        publishUpdateJob(session, dbImageEntity)
    }

    override fun addTag(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        tag: String,
    ) {
        dbImageEntity.asServiceEntity()
        dbImageEntity.addTag(tag)
        session.update(dbImageEntity)

        publishUpdateJob(session, dbImageEntity)
    }

    private fun publishUpdateJob(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
    ) {
        jobPublisher.publish(
            UpdateImagesJob(
                listOf(
                    UpdateImagesJob.Update(
                        imageToken = dbImageEntity.token,
                        sequenceNumber = dbImageEntity.sequence!!,
                        tags = dbImageEntity.tags,
                        type = dbImageEntity.type,
                    ),
                ),
            ),
        )
    }
}
