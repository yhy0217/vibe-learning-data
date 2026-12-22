package com.faire.catalogs.products

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import com.faire.products.ProductCertificationEvent
import com.faire.proto.data.ProductCertificationType

private val PRODUCT_CERTIFICATION_EVENT by
    eventIdentifier<Token<TokenType.PRODUCT_CERTIFICATION>, ProductCertificationEvent>()

fun ServiceEventFixture.createProductCertification(
    productToken: Token<PRODUCT>,
    certificationType: ProductCertificationType,
    active: Boolean = true,
): ProductCertificationEvent {
    val token = tokenGenerator.generateToken<TokenType.PRODUCT_CERTIFICATION>(TokenType.PRODUCT_CERTIFICATION)
    return createEvent(PRODUCT_CERTIFICATION_EVENT, token) {
        ProductCertificationEvent(
            token = token,
            productToken = productToken,
            version = 0,
            certificationType = certificationType,
            deletedAt = if (active) {
                null
            } else {
                FAIRE_EPOCH
            },
        )
    }
}

fun ServiceEventFixture.updateProductCertification(
    productCertificationToken: Token<TokenType.PRODUCT_CERTIFICATION>,
    eventModifier: (productCertificationEvent: ProductCertificationEvent) -> ProductCertificationEvent,
): ProductCertificationEvent {
    return updateEvent(PRODUCT_CERTIFICATION_EVENT, productCertificationToken, eventModifier)
}
