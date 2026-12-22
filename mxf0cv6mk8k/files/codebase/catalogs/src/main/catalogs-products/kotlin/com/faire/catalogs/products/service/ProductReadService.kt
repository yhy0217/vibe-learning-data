package com.faire.catalogs.products.service

import com.faire.catalogs.inventory.api.InventoryLocationReader
import com.faire.catalogs.inventory.api.InventoryQuantitiesByLocationReader
import com.faire.catalogs.inventory.api.LocationInventoryQuantities
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.EnhancedProductFetcher
import com.faire.proto.data.InventoryLocation
import com.faire.proto.product.ProductSignals
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fetches an enhanced product response for API/S2S endpoints. This is the catalogs version of [ProductsReadService],
 * which is using a more specific response proto.
 */
@Singleton
internal class ProductReadService @Inject constructor(
    private val enhancedProductFetcher: EnhancedProductFetcher,
    private val transactor: Transactor,
    private val inventoryQuantitiesByLocationReader: InventoryQuantitiesByLocationReader,
    private val inventoryLocationReader: InventoryLocationReader,
    private val settings: Settings,
) {
    fun fetch(
        productToken: Token<PRODUCT>,
        includeInactivePrepacks: Boolean,
        overrideLocaleKey: LocaleKey?,
        includeTranslationOverrides: Boolean,
    ): EnhancedProductFetcher.EnhancedProductData {
        return transactor.callPrimaryReadOnly { session ->
            enhancedProductFetcher.getEnhancedProduct(
                session = session,
                productToken = productToken,
                overrideLocaleKey = overrideLocaleKey,
                includeInactivePrepacks = includeInactivePrepacks,
                mergePrepacksIntoOptions = false,
                includeNotForIndividualSaleOptions = true,
                includeBackordered = true,
                includeTranslationOverrides = includeTranslationOverrides,
            )
        }
    }

    /**
     * Editor variant of [fetch]: loads the product and its `product_inventory_signals` row inside the SAME
     * read-only transaction, so the badge's eligibility fields (off the product) and the signal row come from
     * one consistent snapshot, then derives the scalar [ProductSignals] via [ProductSignalsBuilder.buildForSingleProduct].
     */
    fun fetchForEditor(
        productToken: Token<PRODUCT>,
        includeInactivePrepacks: Boolean,
        overrideLocaleKey: LocaleKey?,
        includeTranslationOverrides: Boolean,
    ): BrandProductForEditorData {
        return transactor.callPrimaryReadOnly { session ->
            val data = enhancedProductFetcher.getEnhancedProduct(
                session = session,
                productToken = productToken,
                overrideLocaleKey = overrideLocaleKey,
                includeInactivePrepacks = includeInactivePrepacks,
                mergePrepacksIntoOptions = false,
                includeNotForIndividualSaleOptions = true,
                includeBackordered = true,
                includeTranslationOverrides = includeTranslationOverrides,
            )
            val dbSignals = ProductInventorySignalsQueries.findByTokenOrNull(session, productToken)
            val brandToken = checkNotNull(data.product.brandToken).toToken<BRAND>()
            val multiLocationInventory = if (settings.get(brandToken, ENABLE_FBF_MULTI_LOCATION_261026)) {
                MultiLocationInventory(
                    inventoryLocations = inventoryLocationReader.getInventoryLocationsInSession(
                        session = session,
                        brandToken = brandToken,
                        managedBy = null,
                    ),
                    quantitiesByLocation = inventoryQuantitiesByLocationReader.getQuantitiesByLocationInSession(
                        session = session,
                        brandToken = brandToken,
                        productOptionTokens = data.product.options.mapNotNullToSet { it.token?.toToken() },
                    ),
                )
            } else {
                null
            }
            BrandProductForEditorData(
                data = data,
                multiLocationInventory = multiLocationInventory,
                signals = ProductSignalsBuilder.buildForSingleProduct(
                    inventoryStatus = dbSignals?.inventoryStatus,
                    isSellingFast = dbSignals?.isSellingFast ?: false,
                    product = data.product,
                ),
            )
        }
    }

    data class BrandProductForEditorData(
        val data: EnhancedProductFetcher.EnhancedProductData,
        val multiLocationInventory: MultiLocationInventory?,
        val signals: ProductSignals?,
    )

    data class MultiLocationInventory(
        val inventoryLocations: List<InventoryLocation>,
        val quantitiesByLocation: List<LocationInventoryQuantities>,
    )
}
