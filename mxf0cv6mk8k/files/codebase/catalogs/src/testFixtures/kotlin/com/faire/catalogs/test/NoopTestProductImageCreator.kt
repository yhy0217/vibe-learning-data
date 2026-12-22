package com.faire.catalogs.test

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * A no-operation implementation of [TestProductImageCreator] that echoes the input images.
 */
@Singleton
class NoopTestProductImageCreator @Inject internal constructor() : TestProductImageCreator {
    override fun createImagesForProduct(
        brandToken: Token<TokenType.BRAND>,
        productToken: Token<TokenType.PRODUCT>,
        images: List<Image>,
    ): List<Image> = images

    override fun createImagesForProductOption(
        brandToken: Token<TokenType.BRAND>,
        productOptionToken: Token<TokenType.PRODUCT_OPTION>,
        images: List<Image>,
    ): List<Image> = images

    override fun updateImages(images: List<Image>): List<Image> = images
}
