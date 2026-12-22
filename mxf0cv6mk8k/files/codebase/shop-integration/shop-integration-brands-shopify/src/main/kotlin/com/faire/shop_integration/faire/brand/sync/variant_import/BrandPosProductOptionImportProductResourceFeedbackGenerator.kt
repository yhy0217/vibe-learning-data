package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandProductOptionsImportValidator.ValidationResult.Invalid
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductResourceFeedbackGenerator
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImportProductResourceFeedbackGenerator @Inject constructor(
    private val transactor: Transactor,
    private val importValidator: BrandProductOptionsImportValidator,
    private val stringTranslator: StringTranslator,
) : ShopifyProductResourceFeedbackGenerator {
    @Trace
    override fun generate(
        posLinkToken: Token<TokenType.RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
    ): List<String> {
        val message = transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
                ?: return@callPrimaryReadOnly null

            val validationResult = importValidator.validate(session, dbBrandLink.token, posProductId)

            if (validationResult !is Invalid || !validationResult.warnBrand) {
                return@callPrimaryReadOnly null
            }

            val dbPosProduct = session.load(posProductId)
            val localeKey = dbPosProduct.pos_link.getLocaleKey()

            stringTranslator.get(
                localeKey = localeKey,
                key = "retailers_pos.shopify_product_feedback.variant_import_paused",
            )
        }

        return listOfNotNull(message)
    }
}
