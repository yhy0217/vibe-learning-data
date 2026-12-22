@file:TagProductArea(ProductArea.TAXONOMY)

package com.faire.catalogs.products.taxonomy

import com.faire.catalogs.products.ProductInformationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableStringIdentifier
import com.faire.proto.data.ProductInformation

private val PRODUCT_INFORMATION by eventIdentifier<
    Pair<Token<PRODUCT>, ProductInformation.FieldName>,
    ProductInformationEvent,
    >()

fun ServiceEventFixture.createProductInformation(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    fieldName: ProductInformation.FieldName,
    fieldContent: String,
    localizedData: List<ProductInformationEvent.LocalizedData> = listOf(),
    fieldContentLocalizableStringId: LocalizableStringIdentifier? = null,
): ProductInformationEvent {
    return createEvent(PRODUCT_INFORMATION, productToken to fieldName) {
        ProductInformationEvent(
            version = 0,
            productToken = productToken,
            brandToken = brandToken,
            fieldName = fieldName,
            fieldContent = fieldContent,
            localizedData = localizedData,
            fieldContentLocalizableStringId = fieldContentLocalizableStringId,
        )
    }
}

fun ServiceEventFixture.updateProductInformation(
    productToken: Token<PRODUCT>,
    fieldName: ProductInformation.FieldName,
    eventModifier: (event: ProductInformationEvent) -> ProductInformationEvent,
): ProductInformationEvent = updateEvent(PRODUCT_INFORMATION, productToken to fieldName, eventModifier)

fun ServiceEventFixture.getProductInformationForProduct(
    productToken: Token<PRODUCT>,
): Collection<ProductInformationEvent> = getEvents(PRODUCT_INFORMATION).filter { it.productToken == productToken }
