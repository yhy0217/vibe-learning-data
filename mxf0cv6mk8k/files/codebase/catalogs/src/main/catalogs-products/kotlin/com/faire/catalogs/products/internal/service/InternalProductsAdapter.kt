@file:TagProductArea(ProductArea.INTERNAL_API_PRODUCTS)

package com.faire.catalogs.products.internal.service

import com.faire.catalogs.images.service.CatalogsImageFetcher
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides conversion from [DbCatalogProduct] to [InternalProduct].
 */
@Singleton
internal class InternalProductsAdapter @Inject internal constructor(
    private val wireAdapter: WireAdapter,
    private val imageFetcher: CatalogsImageFetcher,
    private val inventoryQuantityReader: InventoryQuantityReader,
) {
    @Trace
    internal fun toInternalProducts(
        session: ReadSession,
        dbProducts: Collection<DbCatalogProduct>,
        includeDeleted: Boolean,
    ): List<InternalProduct> {
        val dbProductsAndOptions = dbProducts.map { dbProduct ->
            dbProduct to if (includeDeleted) dbProduct.optionsIncludingDeleted else dbProduct.getNonDeletedOptions()
        }
        val quantitiesByOption = inventoryQuantityReader.getQuantitiesInSession(
            session = session,
            productOptionTokens = dbProductsAndOptions.flatMapTo(mutableSetOf()) { (_, options) ->
                options.map { it.token }
            },
        )
        return dbProductsAndOptions.map { (dbProduct, options) ->
            with(dbProduct) {
                val sortedImages = images.sorted()
                InternalProduct(
                    idempotenceToken = idempotenceToken,
                    token = token.id,
                    createdAt = createdAt.millis,
                    updatedAt = updatedAt.millis,
                    name = getUntranslatedName(),
                    images = imageFetcher.wire(session, sortedImages),
                    internalImages = imageFetcher.toInternalImages(session, sortedImages),
                    lifecycleState = states.lifecycleState,
                    variationMap = wireAdapter.toWire(variationMap),
                    options = options.map { option ->
                        toInternalProductOption(
                            session = session,
                            dbProductOption = option,
                            availableQuantity = quantitiesByOption[option.token]?.available?.asNullableLong,
                        )
                    },
                    description = description,
                    unitMultiplier = orderability.unitMultiplier,
                    madeInCountry = madeInCountry?.iso3166alpha3,
                )
            }
        }
    }

    @Trace
    private fun toInternalProductOption(
        session: ReadSession,
        dbProductOption: DbCatalogProductOption,
        availableQuantity: Long?,
    ): InternalProductOption {
        return with(dbProductOption) {
            val sortedImages = images.sorted()
            InternalProductOption(
                idempotenceToken = idempotenceToken,
                token = token.id,
                createdAt = createdAt.millis,
                updatedAt = updatedAt.millis,
                productToken = productToken.id,
                variations = getOrderedVariations().map { InternalProductOption.Variation(it.name, it.value) },
                name = getNameFromVariations(),
                images = imageFetcher.wire(session, sortedImages),
                internalImages = imageFetcher.toInternalImages(session, sortedImages),
                sku = brandCode,
                tariffCode = tariffCode,
                hasTesters = hasTesters,
                lifecycleState = states.lifecycleState,
                weight = physicalMeasurements.weight?.weightValue,
                massUnit = physicalMeasurements.weight?.weightUnit,
                availableQuantity = availableQuantity,
                prices = prices.map { toInternalPrice(session, it) },
                orderabilityType = orderability.orderabilityType,
                expectedShipDate = orderability.expectedShipDate?.millis,
                expectedShipWindowDays = orderability.expectedShipWindowDays?.toLong(),
                stopSellingAt = stopSellingAt?.millis,
            )
        }
    }

    private fun toInternalPrice(
        session: ReadSession,
        dbProductOptionPrice: DbCatalogProductOptionPrice,
    ): InternalProductOption.Price {
        return InternalProductOption.Price(
            wholesalePrice = constructWholesalePrice(session, dbProductOptionPrice),
            retailPrice = constructRetailPrice(session, dbProductOptionPrice),
        )
    }

    @Suppress("UNUSED_PARAMETER")
    private fun constructWholesalePrice(
        session: ReadSession,
        dbProductOptionPrice: DbCatalogProductOptionPrice,
    ): FaireMoney? {
        return with(dbProductOptionPrice) {
            if (currency == null || wholesalePriceCents == null) {
                null
            } else {
                moneyOf(wholesalePriceCents!!, currency!!)
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    private fun constructRetailPrice(
        session: ReadSession,
        dbProductOptionPrice: DbCatalogProductOptionPrice,
    ): FaireMoney? {
        return with(dbProductOptionPrice) {
            if (currency == null || retailPriceCents == null) {
                null
            } else {
                moneyOf(retailPriceCents!!, currency!!)
            }
        }
    }
}
