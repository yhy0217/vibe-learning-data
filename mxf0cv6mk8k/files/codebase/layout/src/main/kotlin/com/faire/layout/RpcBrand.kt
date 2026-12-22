package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.search.BrandsCatNavClient

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)

internal data class RpcBrand(
    val token: Token<BRAND>,
    val impressionId: String?,
) {
    companion object {
        /**
         * Convert from BrandsCatNavClient response.
         *
         * @param response The brands category navigation response
         * @return List of RpcBrands with impression IDs
         */
        fun fromCatNav(
            response: BrandsCatNavClient.BrandsCatNavResponse,
        ): List<RpcBrand> {
            val brandTokensWithImpressionIds = response.brandTokenAndImpressionIds.map { it.brandToken }
            if (response.brandTokens != brandTokensWithImpressionIds) {
                logger.error(
                    "Catnav brandTokens do not match brand tokens in brandTokenAndImpressionIds. brandTokens: ${response.brandTokens}; " +
                        "brandTokenAndImpressionIds: $brandTokensWithImpressionIds",
                )
                // Use the brandTokens field as the source of truth rather than brandTokenAndImpressionIds
                return response.brandTokens.map { brandToken ->
                    val impressionId = response.brandTokenAndImpressionIds.firstOrNull { it.brandToken == brandToken }?.impressionId
                    RpcBrand(
                        token = brandToken,
                        impressionId = impressionId,
                    )
                }
            }

            return response.brandTokenAndImpressionIds.map { brand ->
                RpcBrand(
                    token = brand.brandToken,
                    impressionId = brand.impressionId,
                )
            }
        }
    }
}
