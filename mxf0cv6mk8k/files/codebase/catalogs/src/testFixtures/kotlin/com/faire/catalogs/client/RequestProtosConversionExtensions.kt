package com.faire.catalogs.client

import com.faire.address.GeoConstraints
import com.faire.address.toGeoConstraint
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.core.protos.estimateFromName
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyType
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.InternalImage
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import org.joda.time.DateTime

/**
 * A collection of extension functions to convert FakeCatalogsService request protos into other objects commonly used
 * in responses.
 */
internal object RequestProtosConversionExtensions {
    fun BrandProductUpdate.customizationsToWrite(): List<ProductCustomization> =
        customizationsV2?.let { ProductCustomizationsV2Converter.v2ToV1(it) } ?: customizations

    fun BrandProductUpdate.toMinimalProductProto(now: DateTime): Product {
        val token = token ?: Token.generate<PRODUCT>().id
        return Product(
            token = token,
            createdAt = now.millis,
            updatedAt = now.millis,
            brandToken = brandToken,
            name = name,
            description = description,
            shortDescription = shortDescription,
            state = state ?: Product.State.FOR_SALE,
            lifecycleState = lifecycleState ?: Product.LifecycleState.PUBLISHED,
            options = options.map { it.toMinimalProductOption(now, brandToken!!.toToken(), token.toToken()) },
            idempotenceToken = idempotenceToken,
            unitMultiplier = unitMultiplier,
            minOrderQuantity = minOrderQuantity,
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            images = images,
            variationMap = variationMap,
            taxonomyType = taxonomyType,
            expectedShipDate = expectedShipDate,
            orderByDate = orderByDate,
            preorderable = preorderable,
            keepActivePastOrderByDate = keepActivePastOrderByDate,
            expectedShipWindowDays = expectedShipWindowDays,
            attributeValues = attributeValues,
            madeInCountry = madeInCountry,
        )
    }

    private fun BrandProductOptionUpdate.toMinimalProductOption(
        now: DateTime,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): ProductOption {
        val usaPrice = prices.singleOrNull { it.geoConstraint == GeoConstraints.USA_GEOCONSTRAINT }
        return ProductOption(
            token = token ?: Token.generate<PRODUCT_OPTION>().id,
            createdAt = now.millis,
            updatedAt = now.millis,
            productToken = productToken.id,
            brandToken = brandToken.id,
            state = state ?: Product.State.FOR_SALE,
            lifecycleState = lifecycleState ?: Product.LifecycleState.PUBLISHED,
            idempotenceToken = idempotenceToken,
            brandCode = brandCode,
            availableUnits = availableUnits,
            backorderedUntilDate = backorderedUntilDate,
            retailPriceCents = usaPrice?.retailPrice?.amountCents,
            wholesalePriceCents = usaPrice?.wholesalePrice?.amountCents,
            tariffCode = tariffCode,
            images = images,
            variations = variations,
            prices = prices,
            measurements = measurements,
            gtin = gtin,
        )
    }

    fun ProductEvent.toMinimalProductProto(
        now: DateTime,
        options: Collection<ProductOptionEvent>,
        variationMap: ProductVariationMapEvent,
        customizations: List<ProductCustomization> = listOf(),
        attributeValues: List<ProductTaxonomyAttributeValues> = listOf(),
    ): Product {
        return Product(
            token = token.id,
            createdAt = createdAt.millis,
            updatedAt = now.millis,
            brandToken = brandToken.id,
            name = name,
            description = description,
            shortDescription = extraDataForCatalogSync?.shortDescription,
            state = state,
            lifecycleState = lifecycleState,
            options = options.map { it.toMinimalProductOption(now) },
            idempotenceToken = extraDataForCatalogSync?.idempotenceToken,
            unitMultiplier = unitMultiplier,
            minOrderQuantity = minOrderQuantity,
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            images = images,
            variationMap = variationMap.toMinimalProductVariationMap(),
            taxonomyType = taxonomyTypeToken?.let { TaxonomyType(it.id) },
            expectedShipDate = expectedShipDate?.millis,
            orderByDate = extraDataForCatalogSync?.orderByDate?.millis,
            preorderable = preorderable,
            keepActivePastOrderByDate = extraDataForCatalogSync?.keepActivePastOrderByDate,
            expectedShipWindowDays = expectedShipWindowDays?.toLong(),
            madeInCountry = madeInCountry?.name,
            hasMixedShipDates = options.any { it.orderabilityType == PREORDER } &&
                options.any { it.orderabilityType != PREORDER },
            testerPrices = testerPrices.map { it.toProto() },
            customizations = customizations,
            attributeValues = attributeValues,
        )
    }

    private fun ProductVariationMapEvent.toMinimalProductVariationMap(): ProductVariationMap {
        return ProductVariationMap(
            entries = entries.map { entry ->
                ProductVariationMap.Entry(
                    name = entry.name,
                    values = entry.values.map { it.value },
                    type = ProductVariationType.estimateFromName(entry.name),
                    entryValues = entry.values.sortedBy { it.orderIndex }.map { ev ->
                        ProductVariationMap.Entry.Value(
                            value_ = ev.value,
                            image = ev.images.firstOrNull(),
                        )
                    },
                )
            },
        )
    }

    fun ProductOptionEvent.toMinimalProductOption(
        now: DateTime,
    ): ProductOption {
        return ProductOption(
            token = token.id,
            name = name,
            createdAt = extraDataForCatalogSync?.createdAt?.millis,
            updatedAt = now.millis,
            productToken = productToken.id,
            brandToken = brandToken.id,
            state = state,
            lifecycleState = lifecycleState,
            orderabilityType = orderabilityType,
            idempotenceToken = extraDataForCatalogSync?.idempotenceToken,
            brandCode = brandCode,
            backorderedUntilDate = extraDataForCatalogSync?.backorderedUntilDate?.millis,
            tariffCode = tariffCode,
            images = images,
            prices = prices,
            measurements = physicalMeasurements,
            caseMeasurements = caseMeasurements,
            soldInPrePacks = soldInPrePacks,
            expectedShipDate = expectedShipDate?.millis,
            expectedShipWindowDays = expectedShipWindowDays?.toLong(),
            stopSellingAt = extraDataForCatalogSync?.stopSellingAt?.millis,
            gtin = globalTradeItemNumber?.code,
            variations = productVariations.map { eventVariation ->
                ProductVariation(
                    name = eventVariation.name,
                    value_ = eventVariation.value,
                    type = ProductVariationType.estimateFromName(eventVariation.name),
                )
            },
        )
    }

    fun ProductCollectionEvent.toProto(): ProductCollection {
        val extras = extraDataForCatalogSync
        val protoItems = extras?.items?.map { it.toProtoItem() } ?: listOf()
        return ProductCollection(
            token = token.id,
            brandToken = brandToken.id,
            name = extras?.name,
            description = description,
            collectionBundle = extras?.bundle ?: ProductCollection.CollectionBundle.COLLECTION_BUNDLE_UNKNOWN,
            state = state,
            items = protoItems,
            type = ProductCollection.Type.PREPACK,
            hasPreorders = extras?.hasPreorders,
            idempotenceToken = extras?.idempotenceToken,
        )
    }

    fun ProductCollectionEvent.ItemForCatalogSync.toProtoItem(): ProductCollectionItem {
        return ProductCollectionItem(
            token = token.id,
            productToken = productToken?.id,
            productOptionToken = productOptionToken?.id,
            quantity = quantity,
            ordering = ordering,
        )
    }

    fun ProductEvent.TesterPrice.toProto(): ProductTesterPrice {
        return ProductTesterPrice(
            geoConstraint = PriceGeoConstraint(
                country = country?.iso3166alpha3,
                countryGroup = countryGroup,
            ).toGeoConstraint(),
            testerPrice = testerPrice,
        )
    }
}

/**
 * Converts a [ProductEvent] to an [InternalProduct] for internal service communication.
 * Used by fake blocking servers that need to return internal product representations.
 */
fun ProductEvent.toInternalProduct(
    options: List<ProductOptionEvent>,
    variationMap: ProductVariationMapEvent,
    now: DateTime,
): InternalProduct {
    return InternalProduct(
        idempotenceToken = extraDataForCatalogSync?.idempotenceToken,
        token = token.id,
        createdAt = createdAt.millis,
        updatedAt = createdAt.millis,
        name = name,
        images = images,
        internalImages = images.map { it.toInternalImage() },
        lifecycleState = lifecycleState,
        variationMap = variationMap.toInternalProductVariationMap(),
        options = options.map { option -> option.toInternalProductOption(now) },
        description = description,
        unitMultiplier = unitMultiplier,
        madeInCountry = madeInCountry?.iso3166alpha3,
    )
}

/**
 * Converts a [ProductOptionEvent] to an [InternalProductOption] for internal service communication.
 * Used by fake blocking servers that need to return internal product option representations.
 */
fun ProductOptionEvent.toInternalProductOption(
    now: DateTime,
): InternalProductOption {
    return InternalProductOption(
        idempotenceToken = extraDataForCatalogSync?.idempotenceToken,
        token = token.id,
        createdAt = extraDataForCatalogSync?.createdAt?.millis,
        updatedAt = now.millis,
        productToken = productToken.id,
        variations = productVariations.map {
            InternalProductOption.Variation(it.name, it.value)
        },
        name = name,
        images = images,
        internalImages = images.map { it.toInternalImage() },
        sku = brandCode,
        tariffCode = tariffCode,
        hasTesters = hasTesters,
        lifecycleState = lifecycleState,
        weight = physicalMeasurements?.weight,
        massUnit = physicalMeasurements?.massUnit,
        gtin = globalTradeItemNumber?.code,
        prices = prices.map { price ->
            InternalProductOption.Price(
                wholesalePrice = price.wholesalePrice,
                retailPrice = price.retailPrice,
            )
        },
        orderabilityType = orderabilityType,
        expectedShipDate = expectedShipDate?.millis,
        expectedShipWindowDays = expectedShipWindowDays?.toLong(),
        stopSellingAt = extraDataForCatalogSync?.stopSellingAt?.millis,
    )
}

/**
 * Converts a [ProductVariationMapEvent] to a [ProductVariationMap] for internal service communication.
 * Used by fake blocking servers that need to return internal variation map representations.
 */
fun ProductVariationMapEvent.toInternalProductVariationMap(): ProductVariationMap {
    return ProductVariationMap(
        entries = entries.map { entry ->
            ProductVariationMap.Entry(
                name = entry.name,
                values = entry.values.map { it.value },
                type = entry.type,
                entryValues = entry.values.sortedBy { it.orderIndex }.map { ev ->
                    ProductVariationMap.Entry.Value(
                        value_ = ev.value,
                        image = ev.images.firstOrNull(),
                    )
                },
            )
        },
    )
}

private fun Image.toInternalImage(): InternalImage {
    return InternalImage(
        token = token,
        url = url,
        originalUrl = url,
        type = type,
        sequence = sequence,
        tags = tags,
    )
}
