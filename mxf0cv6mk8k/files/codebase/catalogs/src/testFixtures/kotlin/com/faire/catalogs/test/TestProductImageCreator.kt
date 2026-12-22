package com.faire.catalogs.test

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.Image

/**
 * Provides a mechanism for creating images for products and options. In most services, this can be covered by
 * emitting [com.faire.images.ImageEvent]s.
 *
 * See [ReplicationBasedTestProductImageCreator] for a general solution for most services.
 */
interface TestProductImageCreator {
    fun createImagesForProduct(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        images: List<Image>,
    ): List<Image>

    fun createImagesForProductOption(
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
        images: List<Image>,
    ): List<Image>

    fun updateImages(
        images: List<Image>,
    ): List<Image>
}
