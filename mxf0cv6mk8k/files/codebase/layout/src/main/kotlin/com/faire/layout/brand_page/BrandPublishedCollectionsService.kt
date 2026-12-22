package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.Image

interface BrandPublishedCollectionsService {
    fun getPublishedCollectionsSummary(brandToken: Token<BRAND>): PublishedCollectionsSummary

    data class PublishedCollectionsSummary(
        val count: Long,
        val collectionImage: Image? = null,
    )
}
