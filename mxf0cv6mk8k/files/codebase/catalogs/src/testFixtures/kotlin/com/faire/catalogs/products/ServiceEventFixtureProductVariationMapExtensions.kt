@file:TagProductArea(ProductArea.PRODUCTS)

package com.faire.catalogs.products

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.estimateFromName
import com.faire.proto.data.ProductVariationType

private val PRODUCT_VARIATION_MAP by eventIdentifier<Token<PRODUCT>, ProductVariationMapEvent>()

fun ServiceEventFixture.createProductVariationMap(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    vararg entries: ProductVariationMapEvent.Entry,
): ProductVariationMapEvent = createProductVariationMap(productToken, brandToken, entries.toList())

fun ServiceEventFixture.createProductVariationMap(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    entries: Collection<ProductVariationMapEvent.Entry>,
    version: Long = 0L,
): ProductVariationMapEvent = createEvent(PRODUCT_VARIATION_MAP, productToken) {
    ProductVariationMapEvent(
        productToken = productToken,
        brandToken = brandToken,
        version = version,
        entries = entries.toList(),
    )
}

/**
 * Creates (or replaces) the product's variation map from the [ProductOptionEvent.productVariations] of every product
 * option this fixture has already published for [productToken], mirroring the map `ProductBuilder` emits for a product
 * built with `addProductOptionVariant`.
 *
 * `createProductOption` records the variations on the option event only; the separate `product-variation-maps` stream
 * stays empty, so a test that seeds options through [ServiceEventFixture] and then calls [updateProductVariationMap]
 * fails with `NoSuchElementException`. Call this after seeding (or re-seeding) options so the variation map matches
 * them, without reaching for the full `ProductBuilder`.
 */
fun ServiceEventFixture.upsertProductVariationMapFromProductOptions(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
): ProductVariationMapEvent {
    val entries = getProductOptionsByProduct(productToken)
        .flatMap { it.productVariations }
        .groupBy { it.name }
        .map { (name, variations) ->
            ProductVariationMapEvent.Entry(
                name = name,
                type = variations.firstNotNullOfOrNull { it.type } ?: ProductVariationType.estimateFromName(name),
                values = variations.map { it.value }.distinct().mapIndexed { orderIndex, value ->
                    ProductVariationMapEvent.Value(value = value, orderIndex = orderIndex)
                },
            )
        }

    return if (eventExists(PRODUCT_VARIATION_MAP, productToken)) {
        updateProductVariationMap(productToken) { event -> event.copy(entries = entries) }
    } else {
        createProductVariationMap(productToken, brandToken, entries)
    }
}

fun ServiceEventFixture.updateProductVariationMap(
    productToken: Token<PRODUCT>,
    eventModifier: (event: ProductVariationMapEvent) -> ProductVariationMapEvent,
): ProductVariationMapEvent = updateEvent(PRODUCT_VARIATION_MAP, productToken, eventModifier)

fun ServiceEventFixture.singleVariationMap(
    productToken: Token<PRODUCT>,
): ProductVariationMapEvent = getEvent(PRODUCT_VARIATION_MAP, productToken)

fun ServiceEventFixture.singleVariationMapOrNull(
    productToken: Token<PRODUCT>,
): ProductVariationMapEvent? = getEventOrNull(PRODUCT_VARIATION_MAP, productToken)
