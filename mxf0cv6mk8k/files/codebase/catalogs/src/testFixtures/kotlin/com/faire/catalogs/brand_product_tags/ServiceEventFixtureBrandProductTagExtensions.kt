@file:TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)

package com.faire.catalogs.brand_product_tags

import com.faire.catalogs.client.events.BrandProductTagEvent
import com.faire.catalogs.client.events.BrandProductTagRelationEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

private val BRAND_PRODUCT_TAG by eventIdentifier<Token<TokenType.BRAND_PRODUCT_TAG>, BrandProductTagEvent>()
private val BRAND_PRODUCT_TAG_RELATION by
    eventIdentifier<Pair<Token<PRODUCT>, Token<TokenType.BRAND_PRODUCT_TAG>>, BrandProductTagRelationEvent>()

fun ServiceEventFixture.createBrandProductTag(
    brandToken: Token<BRAND>,
    tagName: String,
): BrandProductTagEvent {
    val token = tokenGenerator.generateToken<TokenType.BRAND_PRODUCT_TAG>(TokenType.BRAND_PRODUCT_TAG)
    return createEvent(BRAND_PRODUCT_TAG, token) {
        BrandProductTagEvent(
            token = token,
            brandToken = brandToken,
            version = 0,
            name = tagName,
            deleted = false,
        )
    }
}

fun ServiceEventFixture.updateBrandProductTag(
    token: Token<TokenType.BRAND_PRODUCT_TAG>,
    eventModifier: (event: BrandProductTagEvent) -> BrandProductTagEvent,
): BrandProductTagEvent = updateEvent(BRAND_PRODUCT_TAG, token, eventModifier)

fun ServiceEventFixture.createBrandProductTagRelation(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    brandProductTagToken: Token<TokenType.BRAND_PRODUCT_TAG>,
): BrandProductTagRelationEvent {
    val id = productToken to brandProductTagToken
    return createEvent(BRAND_PRODUCT_TAG_RELATION, id) {
        BrandProductTagRelationEvent(
            brandToken = brandToken,
            productToken = productToken,
            brandProductTagToken = brandProductTagToken,
            version = 0,
            deleted = false,
        )
    }
}

fun ServiceEventFixture.deleteBrandProductTagRelation(
    productToken: Token<PRODUCT>,
    brandProductTagToken: Token<TokenType.BRAND_PRODUCT_TAG>,
): BrandProductTagRelationEvent {
    return updateEvent(
        id = BRAND_PRODUCT_TAG_RELATION,
        storedKey = productToken to brandProductTagToken,
    ) { event ->
        event.copy(
            deleted = true,
        )
    }
}

fun ServiceEventFixture.getBrandProductTagEvents(): Collection<BrandProductTagEvent> {
    return getEvents(BRAND_PRODUCT_TAG)
}

fun ServiceEventFixture.getBrandProductTagRelationEvents(): Collection<BrandProductTagRelationEvent> {
    return getEvents(BRAND_PRODUCT_TAG_RELATION)
}

fun ServiceEventFixture.findOrCreateBrandProductTag(
    brandToken: Token<BRAND>,
    tagName: String,
): BrandProductTagEvent {
    val existing = getBrandProductTagEvents().firstOrNull { event ->
        event.brandToken == brandToken && event.name == tagName
    }
    if (existing == null) {
        return createBrandProductTag(brandToken = brandToken, tagName = tagName)
    }
    if (existing.deleted) {
        return updateBrandProductTag(existing.token) { event -> event.copy(deleted = false) }
    }
    return existing
}

fun ServiceEventFixture.setBrandProductTagRelation(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    brandProductTagToken: Token<TokenType.BRAND_PRODUCT_TAG>,
    deleted: Boolean,
): BrandProductTagRelationEvent {
    val storedKey = productToken to brandProductTagToken
    return if (eventExists(BRAND_PRODUCT_TAG_RELATION, storedKey)) {
        updateEvent(BRAND_PRODUCT_TAG_RELATION, storedKey) { event -> event.copy(deleted = deleted) }
    } else {
        createBrandProductTagRelation(
            brandToken = brandToken,
            productToken = productToken,
            brandProductTagToken = brandProductTagToken,
        )
    }
}
