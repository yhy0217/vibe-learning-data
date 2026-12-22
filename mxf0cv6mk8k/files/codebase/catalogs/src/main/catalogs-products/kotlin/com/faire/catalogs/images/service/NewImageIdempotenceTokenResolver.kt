package com.faire.catalogs.images.service

import com.faire.catalogs.images.service.ProductManagerImageManipulatorActor.NewImageAndIdempotenceToken
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.nullIfBlank
import com.faire.proto.data.Image
import com.faire.proto.product.BrandProductOptionUpdate
import com.google.common.hash.Hashing
import java.util.UUID

private const val KEY_VERSION = "catalogs-new-image-v1"
private const val PRODUCT_IMAGE_OWNER = "product"

/**
 * Picks the idempotence token catalogs sends to the Images service when it creates an image for a product write.
 *
 * Images are created before the product write transaction, so they survive when that transaction rolls back. Large
 * writes (for example a Shopify variant import adding hundreds of options, plus their images at product level) can time
 * out and be retried, and with random tokens every retry created a fresh set of orphaned images. The Images service
 * returns the image it already created for a repeated `(idempotence token, brand)` pair, so with stable tokens enabled
 * new images get a token that is the same on every retry of the same request.
 *
 * The stable token is a hash of the product (its token, or its idempotence token while the product is being created),
 * the image's owner on that product, the image's position within that owner, and the image's URL, width, height,
 * sequence, type and tags. The owner is either the product itself or an option being created, identified by its
 * idempotence token. That keeps the token unique per owner and image, including options that share a URL and a URL
 * repeated on one owner, so two owners never resolve to the same image. Including the metadata means a reused image
 * always already has the metadata the request asks for, since the Images service returns a reused image as stored.
 * Options that already exist or have no idempotence token, and writes without a product scope, get a random token
 * instead.
 */
internal object NewImageIdempotenceTokenResolver {
    fun resolve(
        stableTokensEnabled: Boolean,
        productToken: Token<PRODUCT>?,
        productIdempotenceToken: String?,
        option: BrandProductOptionUpdate?,
        imageIndex: Int,
        image: Image,
    ): String {
        if (!stableTokensEnabled) {
            return randomToken()
        }
        val productScope = productToken?.let { "product:${it.id}" }
            ?: productIdempotenceToken?.nullIfBlank()?.let { "product-idempotence:$it" }
        val imageOwner = when {
            option == null -> PRODUCT_IMAGE_OWNER
            option.token != null -> null
            else -> option.idempotenceToken?.nullIfBlank()?.let { "option:$it" }
        }
        if (productScope == null || imageOwner == null) {
            return randomToken()
        }
        val key = listOf(
            KEY_VERSION,
            productScope,
            imageOwner,
            imageIndex.toString(),
            image.url.orEmpty(),
            image.width?.toString().orEmpty(),
            image.height?.toString().orEmpty(),
            image.sequence?.toString().orEmpty(),
            image.type?.name.orEmpty(),
            image.tags.sorted().joinToString(separator = "") { "${it.length}:$it" },
        ).joinToString(separator = "") { "${it.length}:$it" }
        return Hashing.murmur3_128().hashString(key, Charsets.UTF_8).toString()
    }

    fun <K> withRepeatedTokensRandomized(
        newImagesByOwner: Map<K, List<NewImageAndIdempotenceToken>>,
    ): Map<K, List<NewImageAndIdempotenceToken>> {
        val repeatedTokens = newImagesByOwner.values.flatten()
            .groupingBy { it.idempotenceToken }
            .eachCount()
            .filterValues { it > 1 }
            .keys
        return newImagesByOwner.mapValues { (_, newImages) ->
            newImages.map { newImage ->
                if (newImage.idempotenceToken in repeatedTokens) {
                    newImage.copy(idempotenceToken = randomToken())
                } else {
                    newImage
                }
            }
        }
    }

    private fun randomToken(): String = UUID.randomUUID().toString()
}
