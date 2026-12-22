package com.faire.product

import com.faire.brand.BrandQueries
import com.faire.catalogs.test.TestProductImageCreator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.images.toImage
import com.faire.internal_service.InternalImageService
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.retailers.internal_service.CreateImagesRequest
import com.faire.retailers.internal_service.UpdateImagesRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * As `backend` is currently the "images" service, it requires creating images in the database to satisfy integration
 * testing requirements.
 */
@Singleton
internal class BackendTestProductImageCreator @Inject constructor(
    private val transactor: Transactor,
    private val internalImageService: InternalImageService,
) : TestProductImageCreator {

    override fun createImagesForProduct(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        images: List<Image>,
    ): List<Image> {
        return createImages(brandToken, images)
    }

    override fun createImagesForProductOption(
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
        images: List<Image>,
    ): List<Image> {
        return createImages(brandToken, images)
    }

    override fun updateImages(images: List<Image>): List<Image> {
        return internalImageService.updateImages(images.map { it.toImageUpdate() }).map { it.toImage() }
    }

    private fun createImages(
        brandToken: Token<BRAND>,
        images: List<Image>,
    ): List<Image> {
        val ownerToken by lazy { getOwnerToken(brandToken) }
        val createdImages = internalImageService.createImages(
            images.withIndex().map { (i, image) -> image.toImageCreate(ownerToken, i.toLong()) },
            brandToken = brandToken,
        )
        return createdImages.map { it.toImage() }
    }

    private fun getOwnerToken(brandToken: Token<BRAND>): Token<USER>? {
        return transactor.callReplicaReadOnly { session ->
            BrandQueries.findOwnerUserToken(session, brandToken)
        }
    }
}

private fun Image.toImageCreate(
    ownerToken: Token<USER>?,
    defaultSequence: Long,
): CreateImagesRequest.ImageCreate = CreateImagesRequest.ImageCreate(
    url = url,
    ownerUserToken = ownerToken?.id,
    idempotenceToken = null,
    width = width,
    height = height,
    sequence = sequence ?: defaultSequence,
    type = type,
    tags = tags,
)

private fun Image.toImageUpdate(): UpdateImagesRequest.ImageUpdate = UpdateImagesRequest.ImageUpdate(
    token = token,
    sequence = sequence,
    type = type,
    tags = tags,
)
