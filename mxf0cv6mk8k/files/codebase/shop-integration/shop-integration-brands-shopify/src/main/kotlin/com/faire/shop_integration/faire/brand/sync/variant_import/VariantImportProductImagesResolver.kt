package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.proto.data.Image

internal object VariantImportProductImagesResolver {
    fun imagesForRequest(currentImages: List<Image>, imagesToPromote: List<Image>): List<Image> {
        return currentImages + imagesToPromote.mapIndexed { index, image ->
            image.copy(sequence = currentImages.size + 1 + index.toLong())
        }
    }
}
