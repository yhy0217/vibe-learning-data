package com.faire.catalogs.images

import com.faire.catalogs.images.events.ImageEventConsumer
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_REJECTING_UNDOWNLOADABLE_IMAGE_URLS_261104
import com.faire.common.Token
import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.images.InternalImageClient
import com.faire.images.toImage
import com.faire.images.toImageEvent
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.Image
import com.faire.retailers.internal_service.CreateImagesRequest.ImageCreate
import com.faire.retailers.internal_service.InternalImage
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.ByteString

/**
 * Images service is source of truth for all DbImageEntities.  This class will call the Images service to create any
 * unknown images and synchronously store them locally before returning.
 */
@Singleton
class CatalogsImageFactory @Inject internal constructor(
    private val internalImageClient: InternalImageClient,
    private val imageEventConsumer: ImageEventConsumer,
    private val settings: Settings,
) {
    /** Creates [images] owned by [ownerUserToken]. Fails the same way as [createImagesFromRequests]. */
    fun createImages(images: List<Image>, ownerUserToken: Token<USER>): List<Image> {
        val idempotencePrefix = "$ownerUserToken:${TokenCharGenerators.SECURE.generate()}"
        val createdImages = createImagesFromRequests(
            imageCreateRequests = images.mapIndexed { index, image ->
                image.toImageCreateRequest(ownerUserToken, "$idempotencePrefix:$index")
            },
            brandToken = null,
        )
        return createdImages.map { it.toImage() }
    }

    /**
     * Creates all of [imageCreateRequests] in the Images service and applies the resulting image events locally.
     *
     * With `ENABLE_REJECTING_UNDOWNLOADABLE_IMAGE_URLS_261104` on, creates are all or nothing, and a source URL that
     * can never be downloaded throws a [ProductValidationException] of type `IMAGE_URL_CANNOT_BE_DOWNLOADED` on the
     * `images` field, which reaches the brand as a 400. Call this before changing other image state, so a rejection
     * leaves that state untouched.
     */
    fun createImagesFromRequests(imageCreateRequests: List<ImageCreate>, brandToken: Token<BRAND>?): List<InternalImage> {
        val createdImages = if (settings.get(ENABLE_REJECTING_UNDOWNLOADABLE_IMAGE_URLS_261104)) {
            createImagesRejectingUndownloadableUrls(imageCreateRequests, brandToken)
        } else {
            internalImageClient.createImages(imageCreateRequests, brandToken)
        }
        imageEventConsumer.consumeBatch(createdImages.map { it.toImageEvent() })
        return createdImages
    }

    private fun createImagesRejectingUndownloadableUrls(
        imageCreateRequests: List<ImageCreate>,
        brandToken: Token<BRAND>?,
    ): List<InternalImage> {
        val response = internalImageClient.createCheckedImages(imageCreateRequests, brandToken)
        if (response.rejections.isEmpty()) {
            return response.images
        }

        throw ProductValidationException(
            type = ProductValidationException.Type.IMAGE_URL_CANNOT_BE_DOWNLOADED,
            fieldName = "images",
            debugMessage = "Images can't be downloaded from these URLs: " +
                response.rejections.joinToString { "${it.url} (${it.reason})" },
        )
    }

    fun uploadImage(
        imageData: ByteString,
        ownerUserToken: Token<USER>,
        filename: String,
    ): InternalImage {
        val image = internalImageClient.upload(
            imageData = imageData,
            ownerUserToken = ownerUserToken,
            filename = filename,
        )
        imageEventConsumer.consumeBatch(listOf(image.toImageEvent()))
        return image
    }

    /**
     * Synchronously gets [imageTokens] from the Images service and stores them locally.
     * Returns the images that were successfully fetched.
     */
    fun fetchExistingImages(imageTokens: Set<Token<IMAGE>>): List<Image> {
        if (imageTokens.isEmpty()) return listOf()

        val images = internalImageClient.getInternalImages(imageTokens.toList())
        imageEventConsumer.consumeBatch(images.map { it.toImageEvent() })
        return images.map { it.toImage() }
    }
}

internal fun Image.toImageCreateRequest(ownerUserToken: Token<USER>, idempotenceToken: String): ImageCreate {
    return ImageCreate(
        url = url,
        width = width,
        height = height,
        sequence = sequence,
        tags = tags,
        type = type,
        idempotenceToken = idempotenceToken,
        ownerUserToken = ownerUserToken.id,
    )
}
