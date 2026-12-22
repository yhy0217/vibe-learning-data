@file:TagProductArea(ProductArea.TAXONOMY)

package com.faire.catalogs.products.taxonomy

import com.faire.catalogs.taxonomy.ProductVariationMapEntryAttributeEvent
import com.faire.catalogs.taxonomy.ProductVariationMapEntryValueAttributeValueEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

private val PRODUCT_VARIATION_MAP_ENTRY_ATTRIBUTES by eventIdentifier<
    Pair<Token<PRODUCT>, String>,
    ProductVariationMapEntryAttributeEvent,
    >()

/**
 * Provides the unique identifier information for a variation map entry value attribute value.
 */
data class ProductVariationMapEntryValueAttributeValueEventIdentifier(
    val productToken: Token<PRODUCT>,
    val productVariationName: String,
    val productVariationValue: String,
    val attributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>,
)

private val PRODUCT_VARIATION_MAP_ENTRY_ATTRIBUTE_VALUES by eventIdentifier<
    ProductVariationMapEntryValueAttributeValueEventIdentifier,
    ProductVariationMapEntryValueAttributeValueEvent,
    >()

fun ServiceEventFixture.createProductVariationMapEntryAttribute(
    version: Long,
    deleted: Boolean,
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productVariationName: String,
    taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
): ProductVariationMapEntryAttributeEvent {
    return createEvent(PRODUCT_VARIATION_MAP_ENTRY_ATTRIBUTES, productToken to productVariationName) {
        ProductVariationMapEntryAttributeEvent(
            version = version,
            brandToken = brandToken,
            productToken = productToken,
            productVariationName = productVariationName,
            deleted = deleted,
            taxonomyAttributeToken = taxonomyAttributeToken,
        )
    }
}

fun ServiceEventFixture.batchCreateProductVariationMapEntryAttribute(
    mapper0: (ProductVariationMapEntryAttributeEvent) -> ProductVariationMapEntryAttributeEvent,
    vararg mappers: (ProductVariationMapEntryAttributeEvent) -> ProductVariationMapEntryAttributeEvent,
): List<ProductVariationMapEntryAttributeEvent> {
    val defaultEvent = ProductVariationMapEntryAttributeEvent(
        version = 1L,
        brandToken = "b_dummy".toToken(),
        productToken = "p_dummy".toToken(),
        deleted = false,
        productVariationName = "dummyname",
        taxonomyAttributeToken = "ta_dummy".toToken(),
    )

    return createEvents(
        id = PRODUCT_VARIATION_MAP_ENTRY_ATTRIBUTES,
        defaultEvent = defaultEvent,
        keyExtractor = { productToken to productVariationName },
        eventProviders = listOf(mapper0) + mappers,
    )
}

fun ServiceEventFixture.updateProductVariationMapEntryAttribute(
    productToken: Token<PRODUCT>,
    productVariationName: String,
    eventModifier: (event: ProductVariationMapEntryAttributeEvent) -> ProductVariationMapEntryAttributeEvent,
): ProductVariationMapEntryAttributeEvent = updateEvent(
    id = PRODUCT_VARIATION_MAP_ENTRY_ATTRIBUTES,
    storedKey = productToken to productVariationName,
    eventModifier = eventModifier,
)

fun ServiceEventFixture.createProductVariationMapEntryValueAttributeValue(
    version: Long,
    brandToken: Token<BRAND>,
    deleted: Boolean,
    productToken: Token<PRODUCT>,
    productVariationName: String,
    productVariationValue: String,
    taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>,
): ProductVariationMapEntryValueAttributeValueEvent {
    val eventIdentifier = ProductVariationMapEntryValueAttributeValueEventIdentifier(
        productToken = productToken,
        productVariationName = productVariationName,
        productVariationValue = productVariationValue,
        attributeValueToken = taxonomyAttributeValueToken,
    )
    return createEvent(PRODUCT_VARIATION_MAP_ENTRY_ATTRIBUTE_VALUES, eventIdentifier) {
        ProductVariationMapEntryValueAttributeValueEvent(
            version = version,
            brandToken = brandToken,
            productToken = productToken,
            productVariationName = productVariationName,
            productVariationValue = productVariationValue,
            taxonomyAttributeValueToken = taxonomyAttributeValueToken,
            deleted = deleted,
        )
    }
}

fun ServiceEventFixture.updateProductVariationMapEntryValueAttributeValue(
    productToken: Token<PRODUCT>,
    productVariationName: String,
    productVariationValue: String,
    taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>,
    eventModifier: (event: ProductVariationMapEntryValueAttributeValueEvent) ->
    ProductVariationMapEntryValueAttributeValueEvent,
): ProductVariationMapEntryValueAttributeValueEvent {
    val eventIdentifier = ProductVariationMapEntryValueAttributeValueEventIdentifier(
        productToken = productToken,
        productVariationName = productVariationName,
        productVariationValue = productVariationValue,
        attributeValueToken = taxonomyAttributeValueToken,
    )
    return updateEvent(
        id = PRODUCT_VARIATION_MAP_ENTRY_ATTRIBUTE_VALUES,
        storedKey = eventIdentifier,
        eventModifier = eventModifier,
    )
}

fun ServiceEventFixture.batchCreateProductVariationMapEntryValueAttributeValue(
    mapper0: (ProductVariationMapEntryValueAttributeValueEvent) -> ProductVariationMapEntryValueAttributeValueEvent,
    vararg mappers:
    (ProductVariationMapEntryValueAttributeValueEvent) -> ProductVariationMapEntryValueAttributeValueEvent,
): List<ProductVariationMapEntryValueAttributeValueEvent> {
    val defaultEvent = ProductVariationMapEntryValueAttributeValueEvent(
        version = 1L,
        brandToken = "b_dummy".toToken(),
        productToken = "p_dummy".toToken(),
        deleted = false,
        productVariationName = "dummyname",
        productVariationValue = "dummyvalue",
        taxonomyAttributeValueToken = "tv_dummy".toToken(),
    )

    return createEvents(
        id = PRODUCT_VARIATION_MAP_ENTRY_ATTRIBUTE_VALUES,
        defaultEvent = defaultEvent,
        keyExtractor = {
            ProductVariationMapEntryValueAttributeValueEventIdentifier(
                productToken = productToken,
                productVariationName = productVariationName,
                productVariationValue = productVariationValue,
                attributeValueToken = taxonomyAttributeValueToken,
            )
        },
        eventProviders = listOf(mapper0) + mappers,
    )
}
