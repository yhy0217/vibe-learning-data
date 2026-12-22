package com.faire.catalogs.products.service

import com.faire.address.toGeoConstraint
import com.faire.api.DataUpdateStrategy.MERGE
import com.faire.api.DataUpdateStrategy.REPLACE
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.catalogs.products.customization.service.ProductCustomizationService
import com.faire.catalogs.products.validation.service.ValidatedOptionPrice
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.roundUpToNearest5MinorUnits
import com.faire.money.MoneyChanger
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.DefaultBrandPriceService
import com.faire.product.GeoSpecificPricing
import com.faire.product.ProductCreationSource.Companion.BRAND_SHOP_CURRENCY_CHANGED_SOURCE
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.MerchandisingType.DISPLAY
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductTesterPrice
import com.faire.yawn.pagination.PageNumber
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private const val PRODUCT_LOAD_PAGE_LIMIT = 50

private val logger = Logger.getLogger(ProductArea.BRAND_SHOP_CURRENCY)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOP_CURRENCY)
internal class BrandProductCurrencyUpdater @Inject constructor(
    private val geoSpecificPricing: GeoSpecificPricing,
    private val moneyChanger: MoneyChanger,
    private val transactor: Transactor,
    private val brandPriceDataLoader: DefaultBrandPriceService.DataLoader,
    private val productOptionPriceManager: ProductOptionPriceManager,
    private val productTesterPriceManager: ProductTesterPriceManager,
    private val productCustomizationService: ProductCustomizationService,
    private val productChangeSourceContext: ProductChangeSourceContext,
) {
    fun changeBrandProductsCurrency(
        brandToken: Token<BRAND>,
        targetCurrency: CurrencyUnit,
        sourceCurrency: CurrencyUnit?,
    ) {
        productChangeSourceContext.withChangeSource(BRAND_SHOP_CURRENCY_CHANGED_SOURCE) {
            check(!transactor.inTransaction()) {
                "changeBrandProductsCurrency is going to be moved into a RPC client in catalogs service."
            }

            val resolvedSourceCurrency = sourceCurrency ?: brandPriceDataLoader.getBrandShopCurrency(brandToken)
            var pageNumber = PageNumber.starting()
            var updatedPricesCount = 0L
            do {
                val pageResult = transactor.callPrimary { session ->
                    val pageOfProductTokens = ProductQueries.getPaginatedProductTokensByBrandToken(
                        session = session,
                        brandToken = brandToken,
                        page = pageNumber / PRODUCT_LOAD_PAGE_LIMIT,
                        includeDeleted = true,
                    )
                    ProductPageResult(
                        productCount = pageOfProductTokens.size,
                        updatedPricesCount = updateProductsCurrency(
                            session,
                            pageOfProductTokens,
                            resolvedSourceCurrency,
                            targetCurrency,
                        ),
                    )
                }
                updatedPricesCount += pageResult.updatedPricesCount
                pageNumber = pageNumber.next()
            } while (pageResult.productCount >= PRODUCT_LOAD_PAGE_LIMIT)
            logger.info(
                "Changed products currency for brand $brandToken from $resolvedSourceCurrency " +
                    "(provided: $sourceCurrency) to $targetCurrency. Updated $updatedPricesCount prices.",
            )
        }
    }

    private fun updateProductsCurrency(
        session: WriteSession,
        productTokens: List<Token<PRODUCT>>,
        sourceCurrency: CurrencyUnit,
        targetCurrency: CurrencyUnit,
    ): Long {
        var updatedPricesCount = 0L
        for (dbProduct in ProductQueries.findByTokens(session, productTokens)) {
            val counter = NonDeletedPriceUpdateCounter(dbProduct)
            maybeAddNewPriceToProduct(session, dbProduct, sourceCurrency, targetCurrency, counter)
            maybeAddNewTesterPriceToProduct(session, dbProduct, sourceCurrency, targetCurrency, counter)
            maybeAddNewCustomizationChargeToProduct(session, dbProduct, sourceCurrency, targetCurrency, counter)
            updatedPricesCount += counter.get()
        }
        return updatedPricesCount
    }

    private fun maybeAddNewPriceToProduct(
        session: WriteSession,
        product: DbCatalogProduct,
        sourceCurrency: CurrencyUnit,
        newCurrency: CurrencyUnit,
        counter: NonDeletedPriceUpdateCounter,
    ) {
        for (dbProductOption in product.optionsIncludingDeleted) {
            if (dbProductOption.prices.any { it.currency == newCurrency }) continue

            val sourcePrice = dbProductOption.prices.firstOrNull { it.currency == sourceCurrency }
            // All products are required to have either shop currency price or USD price. If the source currency
            // price is null, then the product must already have a USD price, in what case no action is required.
            if (sourcePrice?.wholesalePriceCents == null && sourcePrice?.retailPriceCents == null) {
                continue
            }

            val newWholesalePrice = convertToTargetCurrencyFaireMoney(
                currentPrice = sourcePrice.wholesalePrice,
                targetCurrency = newCurrency,
            )!!
            val newRetailPrice = convertToTargetCurrencyFaireMoney(
                currentPrice = sourcePrice.retailPrice,
                targetCurrency = newCurrency,
            )!!

            val priceGeoConstraint = geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(newCurrency)
            val targetCurrencyPrice = ValidatedOptionPrice.Update(
                priceGeoConstraint = priceGeoConstraint,
                wholesalePriceMinor = newWholesalePrice.amountCents!!.toULong(),
                retailPriceMinor = newRetailPrice.amountCents!!.toULong(),
                currency = newCurrency,
            )

            // The freeDisplayProduct should only have one active price.
            val method = if (product.merchandisingType == DISPLAY) REPLACE else MERGE

            productOptionPriceManager.createOrUpdatePrices(
                session = session,
                dbOption = dbProductOption,
                prices = mapOf(targetCurrencyPrice.priceGeoConstraint to targetCurrencyPrice),
                method = method,
            )
            if (!dbProductOption.states.isDeleted) counter.increment()
            session.update(product)
        }
    }

    private fun maybeAddNewTesterPriceToProduct(
        session: WriteSession,
        product: DbCatalogProduct,
        sourceCurrency: CurrencyUnit,
        newCurrency: CurrencyUnit,
        counter: NonDeletedPriceUpdateCounter,
    ) {
        if (product.testerPrices.isEmpty() || product.testerPrices.any { it.currency == newCurrency }) return

        // All products with testers are required to have a shop currency price. If the source currency
        // price is null, this product is invalid.
        val sourcePrice = product.allTesterPrices.first { it.currency == sourceCurrency }

        val newTesterPrice = convertToTargetCurrencyFaireMoney(
            currentPrice = sourcePrice.testerPrice,
            targetCurrency = newCurrency,
        )

        val priceGeoConstraint = geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(newCurrency)
        val targetCurrencyTesterPrice = ProductTesterPrice(
            testerPrice = newTesterPrice,
            geoConstraint = priceGeoConstraint.toGeoConstraint(),
        )

        productTesterPriceManager.createOrUpdateTesterPricesWithMerge(
            session = session,
            dbProduct = product,
            testerPrices = listOf(targetCurrencyTesterPrice),
        )
        session.update(product)

        counter.increment()
    }

    private fun maybeAddNewCustomizationChargeToProduct(
        session: WriteSession,
        product: DbCatalogProduct,
        sourceCurrency: CurrencyUnit,
        newCurrency: CurrencyUnit,
        counter: NonDeletedPriceUpdateCounter,
    ) {
        for (customization in product.getCustomizationsIncludingInactive()) {
            val additionalChargeAmounts = customization.additionalChargeAmounts
            if (additionalChargeAmounts.isEmpty()) continue
            if (additionalChargeAmounts.any { it.chargeAmount.currencyUnit() == newCurrency }) continue

            val sourcePrice = additionalChargeAmounts.firstOrNull { it.currency == sourceCurrency }

            // All customization charges are required to have either shop currency price. If the source currency
            // price is null, then the customization is invalid.
            requireNotNull(sourcePrice?.amountMinor)

            val newCustomizationCharge = convertToTargetCurrencyFaireMoney(
                currentPrice = sourcePrice.chargeAmount,
                targetCurrency = newCurrency,
            )

            val priceGeoConstraint = geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(newCurrency)
            val targetCurrencyCharge = ProductCustomizationAdditionalCharge(
                additionalCharge = newCustomizationCharge,
                geoConstraint = priceGeoConstraint.toGeoConstraint(),
            )

            productCustomizationService.upsertUsingCustomizationChargesWithMerge(
                session = session,
                dbProductCustomization = customization,
                additionalChargeAmounts = listOf(targetCurrencyCharge),
            )

            if (customization.active) counter.increment()
            session.update(product)
        }
    }

    private fun convertToTargetCurrencyFaireMoney(
        currentPrice: FaireMoney?,
        targetCurrency: CurrencyUnit,
    ): FaireMoney? {
        return currentPrice?.let { moneyChanger.convert(it, targetCurrency).roundUpToNearest5MinorUnits() }
    }

    private data class ProductPageResult(
        val productCount: Int,
        val updatedPricesCount: Long,
    )

    private class NonDeletedPriceUpdateCounter(dbProduct: DbCatalogProduct) {
        private val isDeleted: Boolean = dbProduct.states.isDeleted

        private var counter: Long = 0
        fun increment() {
            if (!isDeleted) counter += 1
        }

        fun get(): Long = counter
    }
}
