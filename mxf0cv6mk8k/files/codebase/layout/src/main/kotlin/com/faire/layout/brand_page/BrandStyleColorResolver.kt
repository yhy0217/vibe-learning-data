package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandStyleQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandStyleColorResolver @Inject constructor(
    private val transactor: Transactor,
) {
    fun getBrandColorOrNull(brandToken: Token<BRAND>): String? {
        return transactor.callReplicaReadOnly { session ->
            val brandStyle = BrandStyleQueries.findByTokenOrNull(session, brandToken)
            brandStyle?.primaryColorHexCode ?: brandStyle?.secondaryColorHexCode
        }
    }
}
