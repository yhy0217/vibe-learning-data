package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.Image
import com.faire.retailers.internal_service.CreateImageRequest
import com.faire.retailers.internal_service.CreateImageResponse
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.catalog.FaireProductImagePusher.ImageDataForImport
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

@Singleton
internal class FaireProductImagePusher @Inject internal constructor(
    private val transactor: Transactor,
    private val brandFaireInternalClient: BrandFaireInternalClient,
    private val brandLinkScoping: BrandLinkScoping,
) {
    fun pushShopifyProductImagesToFaire(
        shopifyProductId: Id<DbPosProduct>,
        shopifyProductOptionIds: Collection<Id<DbPosProductOption>>,
        idempotenceTokenPrefix: String,
        onFirstImageMissing: () -> Unit = {},
        onAnyImageMissing: (List<ImageDataForImport>, Map<String, Token<IMAGE>>) -> Unit = { _, _ -> },
        onAllImagesMissing: () -> Unit = {},
    ): ImagePushResult {
        val imageDataForImport = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(shopifyProductId)
            val relevantDbProductOptions = dbPosProduct
                .options
                .asSequence()
                .filter { shopifyProductOptionIds.contains(it.id) }

            val productOptionImagesToImport = relevantDbProductOptions
                .map { it.imagesV2 }
                .flatten()
                .toImageDataForProductOptionImageImport(session)

            val productImagesToImport = dbPosProduct.imagesV2.mapIndexedNotNull { index, dbPosImage ->
                // filter out not READY and missing externalUrl images
                if (!dbPosImage.isPosImageEligibleForShopifyImport(session)) {
                    return@mapIndexedNotNull null
                }

                ImageDataForImport(
                    externalId = dbPosImage.externalId!!,
                    url = dbPosImage.externalUrl!!,
                    sequence = index.toLong() + 1L,
                    type = Image.Type.PRODUCT,
                )
            }

            return@callPrimaryReadOnly productImagesToImport + productOptionImagesToImport
        }

        val imageExternalIdToToken = pushImagesToFaire(
            idempotenceTokenPrefix,
            imageDataForImport,
            onFirstImageMissing,
            onAnyImageMissing,
            onAllImagesMissing,
        )
        return ImagePushResult(imageExternalIdToToken)
    }

    /**
     * Pushes images to Faire, de-duplicated by `externalId`.
     *
     * The de-duplication is load-bearing rather than an optimization: a Shopify variant's image is also one of the
     * product's images, so the same `externalId` arrives at both product and option level. Because the missing-image
     * callbacks compare a per-`externalId` result map against this list, leaving the duplicates in counts every
     * shared image as a failed upload.
     */
    fun pushImagesToFaire(
        idempotenceTokenPrefix: String,
        imageDataForImport: List<ImageDataForImport>,
        onFirstImageMissing: () -> Unit = {},
        onAnyImageMissing: (List<ImageDataForImport>, Map<String, Token<IMAGE>>) -> Unit = { _, _ -> },
        onAllImagesMissing: () -> Unit = {},
    ): Map<String, Token<IMAGE>> {
        val uniqueImageDataForImport = imageDataForImport.distinctBy { it.externalId }
        val brandToken = brandLinkScoping.faireBrandToken
        val imageTokensByExternalId = mutableMapOf<String, Token<IMAGE>>()
        for ((imageIndex, imageData) in uniqueImageDataForImport.withIndex()) {
            val result = try {
                pushImageToFaireUsingBuiltInRetries(brandToken, idempotenceTokenPrefix, imageData, imageTokensByExternalId)
            } catch (e: ApiFailureException) {
                logger.error(e, "Failed to upload Shopify image [external id = ${imageData.externalId}] to Faire")
                false
            }

            if (!result && imageIndex == 0) {
                onFirstImageMissing()
            }
        }

        logger.info { "Successfully pushed images from Shopify to Faire: ${imageTokensByExternalId.values}" }

        if (imageTokensByExternalId.size < uniqueImageDataForImport.size) {
            onAnyImageMissing(uniqueImageDataForImport, imageTokensByExternalId)
        }

        if (uniqueImageDataForImport.isNotEmpty() && imageTokensByExternalId.isEmpty()) {
            onAllImagesMissing()
        }

        return imageTokensByExternalId
    }

    private fun pushImageToFaireUsingBuiltInRetries(
        brandToken: Token<BRAND>,
        idempotenceTokenPrefix: String,
        imageDataForImport: ImageDataForImport,
        imageTokensByExternalId: MutableMap<String, Token<IMAGE>>,
    ): Boolean {
        val createImageResponse = brandFaireInternalClient.createImage(
            CreateImageRequest(
                imageUrl = imageDataForImport.url,
                idempotenceToken = "$idempotenceTokenPrefix:${imageDataForImport.externalId}",
                brandToken = brandToken.id,
                sequence = imageDataForImport.sequence,
                type = imageDataForImport.type,
            ),
        )

        if (createImageResponse.success == true) {
            imageTokensByExternalId[imageDataForImport.externalId] = createImageResponse.image!!.token!!.toToken()
            return true
        }

        when (createImageResponse.failureType) {
            CreateImageResponse.FailureType.IMAGE_NOT_FOUND,
            CreateImageResponse.FailureType.IMAGE_FORBIDDEN,
            CreateImageResponse.FailureType.IMAGE_TYPE_UNSUPPORTED,
            -> {
                // Do not retry and skip the image
                logger.info {
                    "Failed to upload Shopify image [external id = ${imageDataForImport.externalId}] due to " +
                        "${createImageResponse.failureType}. Message: ${createImageResponse.failureMessage}"
                }
                return false
            }

            CreateImageResponse.FailureType.REQUEST_TIMEOUT,
            -> throw ApiFailureException(
                ApiFailure(
                    reason = ApiFailureReason.NETWORK_ERROR,
                    message = "Failed to upload Shopify image [external id = ${imageDataForImport.externalId}], " +
                        "request time out: ${createImageResponse.failureMessage}",
                ),
            )

            CreateImageResponse.FailureType.UNKNOWN,
            null,
            -> throw ApiFailureException(
                ApiFailure(
                    reason = ApiFailureReason.SERVICE_UNAVAILABLE_ERROR,
                    message = "Failed to upload Shopify image [external id = ${imageDataForImport.externalId}] " +
                        "to Faire: ${createImageResponse.failureMessage}",
                ),
            )
        }
    }

    data class ImageDataForImport(
        val externalId: String,
        val url: String,
        val sequence: Long?,
        val type: Image.Type?,
    )

    data class ImagePushResult(
        val imageExternalIdToToken: Map<String, Token<IMAGE>>,
    )
}

internal fun DbPosImageV2.isPosImageEligibleForShopifyImport(
    session: ReadSession,
): Boolean {
    return status == DbPosImageV2.Status.READY && externalUrl != null
}

private fun Sequence<DbPosImageV2>.toImageDataForProductOptionImageImport(session: ReadSession): Sequence<ImageDataForImport> {
    return filter { it.isPosImageEligibleForShopifyImport(session) }
        .map { dbPosImage ->
            ImageDataForImport(
                externalId = dbPosImage.externalId!!,
                url = dbPosImage.externalUrl!!,
                sequence = 1L, // Since Shopify only supports one image per product option, the sequence is always 1
                type = Image.Type.PRODUCT_OPTION,
            )
        }
}
