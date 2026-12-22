@file:TagProductArea(ProductArea.TAXONOMY)

package com.faire.catalogs.products.taxonomy

import com.faire.catalogs.products.ProductTaxonomyChangeEvent
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueLocalizedDataEvent
import com.faire.catalogs.taxonomy.ProductTaxonomyTypeSourceEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductTaxonomyTypeSource

private data class ProductTaxonomyAttributeKey(
    val productToken: Token<PRODUCT>,
    val taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
    val taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
)

private val PRODUCT_TAXONOMY_TYPE_SOURCE by eventIdentifier<Token<PRODUCT>, ProductTaxonomyTypeSourceEvent>()
private val PRODUCT_TAXONOMY_ATTRIBUTE_VALUES by eventIdentifier<
    ProductTaxonomyAttributeKey,
    ProductTaxonomyAttributeValueEvent,
    >()
private val PRODUCT_TAXONOMY_ATTRIBUTE_VALUE_LOCALIZED_DATA by eventIdentifier<
    ProductTaxonomyAttributeKey,
    ProductTaxonomyAttributeValueLocalizedDataEvent,
    >()
private val PRODUCT_TAXONOMY_CHANGE by eventIdentifier<Token<PRODUCT>, ProductTaxonomyChangeEvent>()

fun ServiceEventFixture.createProductTaxonomyTypeSource(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    status: ProductTaxonomyTypeSource.Status,
): ProductTaxonomyTypeSourceEvent = createEvent(PRODUCT_TAXONOMY_TYPE_SOURCE, productToken) {
    ProductTaxonomyTypeSourceEvent(
        productToken = productToken,
        version = 1L,
        status = status,
        brandToken = brandToken,
    )
}

fun ServiceEventFixture.updateProductTaxonomyTypeSource(
    productToken: Token<PRODUCT>,
    eventModifier: (productTaxonomyTypeSourceEvent: ProductTaxonomyTypeSourceEvent) -> ProductTaxonomyTypeSourceEvent,
): ProductTaxonomyTypeSourceEvent = updateEvent(PRODUCT_TAXONOMY_TYPE_SOURCE, productToken, eventModifier)

fun ServiceEventFixture.createProductTaxonomyAttributeValue(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
    taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
    intValue: Long? = null,
    strValue: String? = null,
    strValueLocalizableStringId: LocalizableStringIdentifier? = null,
    deleted: Boolean = false,
    source: ProductAttributeValueSource = ProductAttributeValueSource.BRAND_TAG,
): ProductTaxonomyAttributeValueEvent {
    return createEvent(
        PRODUCT_TAXONOMY_ATTRIBUTE_VALUES,
        ProductTaxonomyAttributeKey(productToken, taxonomyAttributeToken, taxonomyAttributeValueToken),
    ) {
        ProductTaxonomyAttributeValueEvent(
            version = 0,
            productToken = productToken,
            brandToken = brandToken,
            taxonomyAttributeToken = taxonomyAttributeToken,
            taxonomyAttributeValueToken = taxonomyAttributeValueToken,
            intValue = intValue,
            strValue = strValue,
            strValueLocalizableStringId = strValueLocalizableStringId,
            deleted = deleted,
            source = source,
        )
    }
}

fun ServiceEventFixture.getProductTaxonomyAttributeValueForAttributeValue(
    taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>,
): List<ProductTaxonomyAttributeValueEvent> {
    return getEvents(PRODUCT_TAXONOMY_ATTRIBUTE_VALUES)
        .filter { it.taxonomyAttributeValueToken == taxonomyAttributeValueToken }
}

fun ServiceEventFixture.getProductTaxonomyAttributeValueForProduct(
    productToken: Token<PRODUCT>,
): List<ProductTaxonomyAttributeValueEvent> {
    return getEvents(PRODUCT_TAXONOMY_ATTRIBUTE_VALUES)
        .filter { it.productToken == productToken }
}

fun ServiceEventFixture.createProductTaxonomyAttributeValues(
    events: List<ProductTaxonomyAttributeValueEvent>,
): List<ProductTaxonomyAttributeValueEvent> {
    val defaultEvent = ProductTaxonomyAttributeValueEvent(
        version = 1L,
        brandToken = "b_dummy".toToken(),
        productToken = "p_dummy".toToken(),
        taxonomyAttributeToken = "ta_dummy".toToken(),
        taxonomyAttributeValueToken = "tv_dummy".toToken(),
        intValue = 0,
        strValue = "dummy_value",
        deleted = false,
        source = ProductAttributeValueSource.BRAND_TAG,
    )
    return createEvents(
        id = PRODUCT_TAXONOMY_ATTRIBUTE_VALUES,
        defaultEvent = defaultEvent,
        keyExtractor = {
            ProductTaxonomyAttributeKey(productToken, taxonomyAttributeToken, taxonomyAttributeValueToken)
        },
        eventProviders = events.map { { _ -> it } }, // convert events list to mappers
    )
}

fun ServiceEventFixture.updateProductTaxonomyAttributeValue(
    productToken: Token<PRODUCT>,
    taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
    taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
    eventModifier: (event: ProductTaxonomyAttributeValueEvent) -> ProductTaxonomyAttributeValueEvent,
): ProductTaxonomyAttributeValueEvent = updateEvent(
    id = PRODUCT_TAXONOMY_ATTRIBUTE_VALUES,
    storedKey = ProductTaxonomyAttributeKey(productToken, taxonomyAttributeToken, taxonomyAttributeValueToken),
    eventModifier = eventModifier,
)

fun ServiceEventFixture.createProductTaxonomyAttributeValueLocalizedData(
    productToken: Token<PRODUCT>,
    taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
    taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
    localeKey: LocaleKey,
    strValueTranslation: Translation? = null,
    brandToken: Token<BRAND>,
    source: ProductAttributeValueSource = ProductAttributeValueSource.BRAND_TAG,
): ProductTaxonomyAttributeValueLocalizedDataEvent {
    return createEvent(
        id = PRODUCT_TAXONOMY_ATTRIBUTE_VALUE_LOCALIZED_DATA,
        storeKey = ProductTaxonomyAttributeKey(productToken, taxonomyAttributeToken, taxonomyAttributeValueToken),
    ) {
        ProductTaxonomyAttributeValueLocalizedDataEvent(
            version = 0,
            productToken = productToken,
            taxonomyAttributeToken = taxonomyAttributeToken,
            taxonomyAttributeValueToken = taxonomyAttributeValueToken,
            source = source,
            localeKey = localeKey,
            strValueTranslation = strValueTranslation,
            brandToken = brandToken,
        )
    }
}

fun ServiceEventFixture.createProductTaxonomyChange(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    oldTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    newTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status?,
): ProductTaxonomyChangeEvent = createEvent(PRODUCT_TAXONOMY_CHANGE, productToken) {
    ProductTaxonomyChangeEvent(
        productToken = productToken,
        brandToken = brandToken,
        oldTaxonomyTypeToken = oldTaxonomyTypeToken,
        newTaxonomyTypeToken = newTaxonomyTypeToken,
        taxonomyTypeSourceStatus = taxonomyTypeSourceStatus,
    )
}
