package com.faire.catalogs.products.service

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.validation.service.ValidatedOptionPrice
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.compareTo
import com.faire.core.money.currencyUnit
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.localization.LocaleKey
import com.faire.money.MoneyChanger
import com.faire.orders.return_orders.ReturnableHolidayProducts
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.InsiderProductsSetting.NON_RETURNABLE_PARTNER_BRANDS
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.Product.NonReturnableReason
import com.faire.proto.data.Product.NonReturnableReason.CBD
import com.faire.proto.data.Product.NonReturnableReason.FACE_MASK
import com.faire.proto.data.Product.NonReturnableReason.NOT_RETURNABLE_FOR_BRAND
import com.faire.proto.data.Product.NonReturnableReason.OVER_RETAIL_PRICE_LIMIT
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.ProductSetting
import com.faire.settings.Settings
import com.faire.taxonomy.TaxonomyCoreSettings.TAXONOMY_TYPES_TOKENS_FOR_CBD
import com.faire.taxonomy.TaxonomyCoreSettings.TAXONOMY_TYPES_TOKENS_FOR_FACE_MASKS
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETURNS)
/**
 * update the product ignoredNonReturnableReason
 */
internal class ReturnabilityUpdater @Inject constructor(
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val returnableHolidayProducts: ReturnableHolidayProducts,
    private val settings: Settings,
    private val moneyChanger: MoneyChanger,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val productFetcher: CatalogProductFetcher,
) {
    fun updateNonReturnability(
        productToken: Token<PRODUCT>,
        ignoredReason: NonReturnableReason?,
    ): Product {
        return transactor.callPrimary { session ->
            val dbProduct = productFetcher.findMutableByToken(session, productToken)
            updateNonReturnabilityInSession(session, dbProduct, ignoredReason)

            wireAdapter.toWire(dbProduct)
        }
    }

    fun updateNonReturnabilityInSession(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        ignoredReason: NonReturnableReason?,
    ) {
        dbProduct.ignoredNonReturnableReason = ignoredReason
        recalculateNonReturnableReason(session, dbProduct)
        session.update(dbProduct)
    }

    /**
     * This function computes the change from the current DbProduct to what the new values are setting it to,
     * so it needs to be called before updating the DbProduct.
     */
    fun updateNonReturnableReason(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        newName: String?,
        newDescription: String?,
        newTaxonomyType: Token<TAXONOMY_TYPE>?,
        catalogLocaleKey: LocaleKey,
        validatedOptions: List<ValidatedProductOptionData>,
        updateMask: FieldMaskTree<BrandProductUpdate>,
    ) {
        val oldName = dbProduct.getNameForLocale(catalogLocaleKey)
        val updatedName = if (updateMask.contains(BrandProductUpdate::name) && newName != null) {
            newName
        } else {
            oldName
        }

        val oldDescription = dbProduct.getDescriptionForLocale(catalogLocaleKey)
        val updatedDescription = if (updateMask.contains(BrandProductUpdate::description) && newDescription != null) {
            newDescription
        } else {
            oldDescription
        }

        // For historical reasons, this gets called as part of product creation, but after the name is already set.
        // Therefore, we need to include both name and description if either changes.
        val productKeywords = if (updatedName != oldName || updatedDescription != oldDescription) {
            listOfNotNull(updatedName, updatedDescription)
        } else {
            listOf()
        }

        val taxonomyTypeToken = if (updateMask.contains(BrandProductUpdate::taxonomyType) &&
            newTaxonomyType != null &&
            newTaxonomyType != dbProduct.taxonomyTypeToken
        ) {
            newTaxonomyType
        } else {
            null
        }

        val optionRetailPrices = if (!updateMask.contains(BrandProductUpdate::options)) {
            // Non-option updates should preserve price-based returnability without forcing ProductManager
            // to merge untouched options into the validated request.
            dbProduct.getNonDeletedOptions().asSequence()
                .flatMap { it.prices }
                .mapNotNull { it.retailPrice }
        } else {
            validatedOptions.asSequence()
                .flatMap { it.prices.values }
                .mapNotNull { (it as? ValidatedOptionPrice.Update)?.retailPrice() }
        }

        updateNonReturnableReason(
            session = session,
            dbProduct = dbProduct,
            taxonomyTypeToken = taxonomyTypeToken,
            productKeywords = productKeywords,
            optionRetailPrices = optionRetailPrices,
        )
    }

    private fun updateNonReturnableReason(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        productKeywords: List<String>,
        optionRetailPrices: Sequence<FaireMoney>,
    ) {
        val ignoredReason = dbProduct.ignoredNonReturnableReason

        if (ignoredReason != NonReturnableReason.DISPLAY_PRODUCT &&
            dbProduct.merchandisingType == Product.MerchandisingType.DISPLAY
        ) {
            dbProduct.nonReturnableReason = NonReturnableReason.DISPLAY_PRODUCT
            return
        }

        if (productKeywords.isNotEmpty()) {
            if (ignoredReason != NonReturnableReason.HOLIDAY &&
                returnableHolidayProducts.productHasNonReturnableHolidayKeywords(*productKeywords.toTypedArray())
            ) {
                dbProduct.nonReturnableReason = NonReturnableReason.HOLIDAY
                return
            }
            if (dbProduct.nonReturnableReason == NonReturnableReason.HOLIDAY) {
                dbProduct.nonReturnableReason = null
            }
        }

        if (ignoredReason != OVER_RETAIL_PRICE_LIMIT && isAnyOptionOverRetailPriceLimit(optionRetailPrices)) {
            dbProduct.nonReturnableReason = OVER_RETAIL_PRICE_LIMIT
            return
        }
        if (dbProduct.nonReturnableReason == OVER_RETAIL_PRICE_LIMIT) {
            dbProduct.nonReturnableReason = null
        }

        if (taxonomyTypeToken != null) {
            if (ignoredReason != FACE_MASK &&
                taxonomyTypeToken in settings.get(TAXONOMY_TYPES_TOKENS_FOR_FACE_MASKS)
            ) {
                dbProduct.nonReturnableReason = FACE_MASK
                return
            }
            if (dbProduct.nonReturnableReason == FACE_MASK) {
                dbProduct.nonReturnableReason = null
            }
            if (ignoredReason != CBD &&
                taxonomyTypeToken in settings.get(TAXONOMY_TYPES_TOKENS_FOR_CBD)
            ) {
                dbProduct.nonReturnableReason = CBD
                return
            }
            if (dbProduct.nonReturnableReason == CBD) {
                dbProduct.nonReturnableReason = null
            }
        }

        if (ignoredReason != NOT_RETURNABLE_FOR_BRAND &&
            dbProduct.brandToken in settings.get(NON_RETURNABLE_PARTNER_BRANDS)
        ) {
            dbProduct.nonReturnableReason = NOT_RETURNABLE_FOR_BRAND
            return
        }
        if (dbProduct.nonReturnableReason == NOT_RETURNABLE_FOR_BRAND) {
            dbProduct.nonReturnableReason = null
        }
    }

    private fun isAnyOptionOverRetailPriceLimit(optionRetailPrices: Sequence<FaireMoney>): Boolean {
        val maxReturnablePrice = settings.get(ProductSetting.MAX_RETURNABLE_PRODUCT_RETAIL_PRICE)
        return optionRetailPrices
            .map { retailPrice ->
                if (retailPrice.currency != maxReturnablePrice.currency) {
                    moneyChanger.convert(retailPrice, maxReturnablePrice.currencyUnit())
                } else {
                    retailPrice
                }
            }
            .any { it > maxReturnablePrice }
    }

    private fun recalculateNonReturnableReason(session: WriteSession, dbProduct: DbCatalogProduct) {
        if (BrandQueries.findByToken(session, dbProduct.brandToken).ownerUserToken == null) {
            // brand has no owner, probably a test brand
            dbProduct.nonReturnableReason = NonReturnableReason.UNKNOWN
            return
        }

        val localeKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(dbProduct.brandToken)
        updateNonReturnableReason(
            session = session,
            dbProduct = dbProduct,
            taxonomyTypeToken = dbProduct.taxonomyTypeToken,
            productKeywords = listOfNotNull(
                dbProduct.getNameForLocale(localeKey),
                dbProduct.getDescriptionForLocale(localeKey),
            ),
            optionRetailPrices = dbProduct.getNonDeletedOptions().asSequence()
                .flatMap { it.prices }
                .mapNotNull { it.retailPrice },
        )
    }
}
