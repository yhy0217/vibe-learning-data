package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.shopify_sales_channel.BrandPosProductOptionValidator.ValidationError
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductValidationResults
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

@Singleton
internal class ShopifyDbPosProductValidator @Inject internal constructor(
    private val dbShopifyPosProductValidationResultsFactory: DbShopifyPosProductValidationResults.Factory,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) {
    fun validateAndPostProductResourceFeedback(
        posLinkToken: Token<RETAILER_POS_LINK>,
        dbPosProductId: Id<DbPosProduct>,
        delaySeconds: Long = 0,
    ) {
        val faireBrandShopCurrency = getFaireBrandCurrency(posLinkToken)
        if (faireBrandShopCurrency == null) {
            logger.error("Could not find Faire brand currency for $posLinkToken, skipping sending product resource feedback")
            return
        }

        if (checkRequiredFieldsToBePublishedToFaire(dbPosProductId, faireBrandShopCurrency)) {
            val delaySecondsCappedToMax = minOf(Duration.ofSeconds(delaySeconds), jobPublisher.maxDelay)
            jobPublisher.publish(
                job = TriggerPostShopifyProductResourceFeedbackJob(
                    posLinkToken = posLinkToken,
                    posProductId = dbPosProductId,
                ),
                delay = delaySecondsCappedToMax,
            )
        }
    }

    /**
     * This function is to compute validation results for a Shopify pos product,
     * Checking all required fields of the product to be published to Faire.
     */

    private fun checkRequiredFieldsToBePublishedToFaire(
        dbPosProductId: Id<DbPosProduct>,
        faireBrandShopCurrency: CurrencyUnit,
    ): Boolean {
        var validationFailedOrChanged = false
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(dbPosProductId)
            val productImageMissing = dbPosProduct.imagesV2.isEmpty()
            val nonDeletedDbPosProductOptions = dbPosProduct.options.filterNot { it.deleted }
            val productHasMoreThanThreeVariants = dbPosProduct.variation_orderings.size > MAX_SUPPORTED_PRODUCT_VARIANTS
            val productHasMoreThanMaxSupportedOptions = dbPosProduct.totalOptions?.let { totalOptions ->
                // The setting referrers to the number of variants on Shopify, but our terminology for variants on Shopify is
                // options on Faire.
                totalOptions > settings.get(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS)
            } == true

            val posProductOptionValidationErrors =
                nonDeletedDbPosProductOptions.fold(setOf<ValidationError>()) { errors, dbPosProductOption ->
                    errors + BrandPosProductOptionValidator.validate(session, dbPosProductOption, faireBrandShopCurrency)
                }

            val productOptionPricesMissing = ValidationError.MISSING_PRICE in posProductOptionValidationErrors
            val pricesHaveNonPositiveValues = ValidationError.NON_POSITIVE_PRICE in posProductOptionValidationErrors
            val pricesMismatchBrandCurrency = ValidationError.CURRENCY_MISMATCH in posProductOptionValidationErrors

            val dbExistingValidationResults = ShopifyPosProductValidationResultsQueries.findByPosProductId(
                session = session,
                posProductId = dbPosProduct.id,
            )
            val validationFailed = productImageMissing
                || productOptionPricesMissing
                || pricesHaveNonPositiveValues
                || pricesMismatchBrandCurrency
                || productHasMoreThanThreeVariants
                || productHasMoreThanMaxSupportedOptions

            if (dbExistingValidationResults != null) {
                validationFailedOrChanged = validationFailed
                if (
                    dbExistingValidationResults.productImageMissing != productImageMissing
                    || dbExistingValidationResults.productOptionPricesMissing != productOptionPricesMissing
                    || dbExistingValidationResults.productOptionsHaveNonPositivePrices != pricesHaveNonPositiveValues
                    || dbExistingValidationResults.productOptionPricesMismatchBrandCurrency != pricesMismatchBrandCurrency
                    || dbExistingValidationResults.productHasMoreThanThreeVariants != productHasMoreThanThreeVariants
                    || dbExistingValidationResults.productHasMoreThanMaxSupportedOptions != productHasMoreThanMaxSupportedOptions
                ) {
                    dbExistingValidationResults.apply {
                        this.productImageMissing = productImageMissing
                        this.productOptionPricesMissing = productOptionPricesMissing
                        this.productOptionsHaveNonPositivePrices = pricesHaveNonPositiveValues
                        this.productOptionPricesMismatchBrandCurrency = pricesMismatchBrandCurrency
                        this.productHasMoreThanThreeVariants = productHasMoreThanThreeVariants
                        this.productHasMoreThanMaxSupportedOptions = productHasMoreThanMaxSupportedOptions
                    }
                    session.save(dbExistingValidationResults)
                    validationFailedOrChanged = true
                }
            } else {
                dbShopifyPosProductValidationResultsFactory.create(
                    session = session,
                    dbPosProduct = dbPosProduct,
                    productImageMissing = productImageMissing,
                    productOptionPricesMissing = productOptionPricesMissing,
                    productOptionsHaveNonPositivePrices = pricesHaveNonPositiveValues,
                    productOptionPricesMismatchBrandCurrency = pricesMismatchBrandCurrency,
                    productHasMoreThanThreeOptions = productHasMoreThanThreeVariants,
                    productHasMoreThanMaxSupportedVariants = productHasMoreThanMaxSupportedOptions,
                )

                // We don't push product resource feedback when the validation results are created in a valid state because
                // the Shopify product is already in a valid state in Shopify and we don't need to push the resource feedback.
                validationFailedOrChanged = validationFailed
            }
        }
        return validationFailedOrChanged
    }

    private fun getFaireBrandCurrency(posLinkToken: Token<RETAILER_POS_LINK>): CurrencyUnit? {
        return transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.findFaireShopCurrencyByPosLinkTokenOrNull(session, posLinkToken)
        }
    }

    companion object {
        const val MAX_SUPPORTED_PRODUCT_VARIANTS = 3
    }
}
