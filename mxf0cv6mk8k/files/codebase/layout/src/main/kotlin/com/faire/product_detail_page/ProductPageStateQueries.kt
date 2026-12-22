package com.faire.product_detail_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.protos.ProductPrepackSettingsExtensions
import com.faire.layout.persistence.ProductLeadTimeQueries
import com.faire.layout.persistence.ProductPrepackSettingsQueries
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.ReadSession
import com.faire.proto.data.ProductLeadTimeConfig
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.ProductPrepackSettings

internal object ProductPageStateQueries {
    /**
     * Every requested product is present in the result; a product without a replicated row gets the default settings.
     */
    fun findPrepackSettings(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductPrepackSettings> {
        val prepackSettingsByProductToken = ProductPrepackSettingsQueries.findByProductTokens(session, productTokens)
        return productTokens.associateWith { productToken ->
            prepackSettingsByProductToken[productToken]
                ?.let { prepackSettings ->
                    ProductPrepackSettings(
                        productToken = prepackSettings.productToken.id,
                        enableOpenSizingForUnpublishedPrePacks = prepackSettings.enableOpenSizingForUnpublishedPrePacks,
                    )
                }
                ?: ProductPrepackSettingsExtensions.getDefaultSettings(productToken)
        }
    }

    /**
     * A product-level override applies only when *both* bounds are set. The replica permits a row
     * with exactly one bound (see `DbProductLeadTime.updateBounds` in catalogs), and such a row MUST
     * be left out so that the brand-level lead time is used instead.
     */
    fun findLeadTimeOverrides(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductLeadTimeConfig> {
        return ProductLeadTimeQueries.findByProductTokens(session, productTokens)
            .mapNotNull { (productToken, productLeadTime) ->
                val lowerBoundLeadTimeDays = productLeadTime.lowerBoundLeadTimeDays ?: return@mapNotNull null
                val upperBoundLeadTimeDays = productLeadTime.upperBoundLeadTimeDays ?: return@mapNotNull null
                productToken to ProductLeadTimeConfig(
                    lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
                    upperBoundLeadTimeDays = upperBoundLeadTimeDays,
                )
            }
            .toMap()
    }

    fun findOrderabilityCounts(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductOrderabilityCounts> {
        return ProductsQueries.getOrderabilityCountsByTokens(session, productTokens)
            .mapValues { (_, counts) ->
                ProductOrderabilityCounts(
                    preorderableOptionsCount = counts.preorderableOptionsCount,
                    immediatelyOrderableOptionsCount = counts.immediatelyOrderableOptionsCount,
                )
            }
    }
}
