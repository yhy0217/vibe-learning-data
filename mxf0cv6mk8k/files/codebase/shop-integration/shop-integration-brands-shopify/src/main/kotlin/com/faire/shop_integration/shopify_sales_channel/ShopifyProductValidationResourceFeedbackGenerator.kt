package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.shopify_sales_channel.ShopifyDbPosProductValidator.Companion.MAX_SUPPORTED_PRODUCT_VARIANTS
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * This class generates product feedback to Shopify for a given product based on the output of
 * [ShopifyDbPosProductValidator].
 *
 * @see [PostShopifyProductResourceFeedbackJobHandler]
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopifyProductValidationResourceFeedbackGenerator @Inject internal constructor(
    private val transactor: Transactor,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) : ShopifyProductResourceFeedbackGenerator {
    override fun generate(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
    ): List<String> {
        return transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(posProductId)
            val dbValidationResults = ShopifyPosProductValidationResultsQueries.findByPosProductId(session, posProductId)
                ?: error("Cannot find validation results for Shopify pos_product [id:$dbPosProduct]")
            val faireBrandShopCurrency = BrandLinkQueries.findFaireShopCurrencyByPosLinkTokenOrNull(session, posLinkToken)
                ?: error("Could not find Faire brand currency for $posLinkToken")

            val localeKey = dbPosProduct.pos_link.getLocaleKey()
            val actionMessages = mutableListOf<String>()
            if (dbValidationResults.productImageMissing) {
                actionMessages.add(
                    stringTranslator.get(
                        localeKey = localeKey,
                        key = "retailers_pos.shopify_product_feedback.missing_images",
                    ),
                )
            }
            if (dbValidationResults.productOptionPricesMissing || dbValidationResults.productOptionsHaveNonPositivePrices) {
                actionMessages.add(
                    stringTranslator.get(
                        localeKey = localeKey,
                        key = "retailers_pos.shopify_product_feedback.missing_prices",
                    ),
                )
            }
            if (dbValidationResults.productOptionPricesMismatchBrandCurrency) {
                val message = if (faireBrandShopCurrency == CurrencyUnit.USD) {
                    stringTranslator.get(
                        localeKey,
                        "retailers_pos.shopify_product_feedback.prices_mismatch_currency_usd_store",
                    )
                } else {
                    stringTranslator.get(
                        localeKey,
                        "retailers_pos.shopify_product_feedback.prices_mismatch_currency_v2",
                        faireBrandShopCurrency,
                    )
                }
                actionMessages.add(message)
            }
            if (dbValidationResults.productHasMoreThanThreeVariants) {
                val message = stringTranslator.get(
                    localeKey,
                    "retailers_pos.shopify_product_feedback.product_has_more_than_max_supported_options",
                    MAX_SUPPORTED_PRODUCT_VARIANTS,
                )
                actionMessages.add(message)
            }
            if (dbValidationResults.productHasMoreThanMaxSupportedOptions) {
                val maxSupportedOptions = settings.get(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS)
                val message = stringTranslator.get(
                    localeKey,
                    "retailers_pos.shopify_product_feedback.product_has_more_than_max_supported_variants",
                    maxSupportedOptions,
                )
                actionMessages.add(message)
            }

            actionMessages
        }
    }
}
