package com.faire.catalogs.test

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.images.ImageEvent
import com.faire.images.createImage
import com.faire.images.updateImage
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides a straight-forward implementation of [TestProductImageCreator] that creates images for products and
 * product options via events.
 * This mechanism is useful in all services _except_ the service that owns images.
 */
@Singleton
class ReplicationBasedTestProductImageCreator @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) : TestProductImageCreator {

    override fun createImagesForProduct(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        images: List<Image>,
    ): List<Image> = createImages(images)

    override fun createImagesForProductOption(
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
        images: List<Image>,
    ): List<Image> = createImages(images)

    // TODO(FD-214760): use the brandToken to find the owner user for the images
    private fun createImages(images: List<Image>): List<Image> {
        return images.map { image ->
            val event = serviceEventFixture.createImage(image)
            image.copy(token = event.token.id)
        }
    }

    override fun updateImages(images: List<Image>): List<Image> {
        return images.map { image ->
            val updatedEvent = serviceEventFixture.updateImage(image.token!!.toToken()) { event ->
                event.copy(
                    tags = image.tags.toSet(),
                    url = image.url ?: event.url,
                    type = image.type ?: event.type,
                    width = image.width ?: event.width,
                    height = image.height ?: event.height,
                    sequence = image.sequence ?: event.sequence,
                )
            }
            updatedEvent.toImage()
        }
    }

    private fun ImageEvent.toImage(): Image {
        return Image(
            token = token.id,
            width = width,
            height = height,
            sequence = sequence,
            url = url,
            type = type,
            tags = tags.toList(),
        )
    }
}
