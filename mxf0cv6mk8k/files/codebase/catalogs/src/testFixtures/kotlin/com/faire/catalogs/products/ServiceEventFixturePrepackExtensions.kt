@file:TagProductArea(ProductArea.PREPACKS)

package com.faire.catalogs.products

import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.prepack.ProductCollectionLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.proto.data.ProductCollection

private val PREPACKS by eventIdentifier<Token<PREPACK>, ProductCollectionEvent>()
private val PREPACK_TRANSLATIONS by eventIdentifier<
    Pair<Token<PREPACK>, LocaleKey>,
    ProductCollectionLocalizedDataEvent,
    >()

/**
 * Unlike the PrepackManager, this will NOT update the `soldInPrepacks` state of the options in the prepack.
 * If needed for a test, explicitly call [ServiceEventFixture.setOptionsSoldInPrepack].
 */
fun ServiceEventFixture.createPrepack(
    brandToken: Token<BRAND>,
    name: String? = "a name",
    description: String? = "some description",
    bundle: ProductCollection.CollectionBundle? = ProductCollection.CollectionBundle.STORE_TYPE,
    state: ProductCollection.State = ProductCollection.State.ARCHIVED,
    ordering: Int? = 1,
    hasPreorders: Boolean = true,
    items: List<ProductCollectionEvent.ItemForCatalogSync> = listOf(),
    idempotenceToken: String? = null,
): ProductCollectionEvent {
    val token = this.tokenGenerator.generateToken<PREPACK>(PREPACK)
    return createEvent(PREPACKS, token) {
        ProductCollectionEvent(
            token = token,
            brandToken = brandToken,
            version = 1,
            state = state,
            // The prepack manager set's a prepack's description using DbMutableProductCollection.setPrepackStructure.
            // Thus the description will never be null, even if it was null in the original request.
            description = description ?: "fake-pre-pack-structure",
            prepackItems = items.map { item ->
                ProductCollectionEvent.Item(
                    token = item.token,
                    productOptionToken = item.productOptionToken!!,
                    productToken = item.productToken!!,
                    quantity = item.quantity,
                )
            },
            inactivePrepackItems = listOf(), // Not used in catalogs entity sync
            extraDataForCatalogSync = ProductCollectionEvent.ExtraDataForCatalogSync(
                name = name,
                bundle = bundle,
                ordering = ordering,
                idempotenceToken = idempotenceToken ?: token.id,
                hasPreorders = hasPreorders,
                items = items,
            ),
        )
    }
}

fun ServiceEventFixture.setOptionsSoldInPrepack(items: List<ProductCollectionEvent.ItemForCatalogSync> = listOf()) {
    for (item in items) {
        updateProductOption(item.productOptionToken!!) {
            it.copy(soldInPrePacks = true)
        }
    }
}

fun ServiceEventFixture.createPrepackAndUpdateOptions(collection: ProductCollection): ProductCollectionEvent {
    val event = createPrepack(
        brandToken = collection.brandToken!!.toToken(),
        name = collection.name,
        description = collection.description,
        state = collection.state ?: ProductCollection.State.PUBLISHED,
        hasPreorders = collection.hasPreorders ?: false,
        items = collection.items.map { item ->
            ProductCollectionEvent.ItemForCatalogSync(
                token = item.token?.toToken() ?: Token.generate(),
                productOptionToken = item.productOptionToken!!.toToken(),
                productToken = item.productToken!!.toToken(),
                quantity = item.quantity!!,
                ordering = item.ordering ?: 0,
            )
        },
    )
    setOptionsSoldInPrepack(event.extraDataForCatalogSync!!.items!!)
    return event
}

fun ServiceEventFixture.updatePrepack(
    productCollectionToken: Token<PREPACK>,
    eventModifier: (event: ProductCollectionEvent) -> ProductCollectionEvent,
): ProductCollectionEvent = updateEvent(PREPACKS, productCollectionToken, eventModifier)

fun ServiceEventFixture.createPrepackTranslation(
    brandToken: Token<BRAND>,
    productCollectionToken: Token<PREPACK>,
    localeKey: LocaleKey = LocaleKey.ENGLISH,
    nameTranslation: Translation? = null,
    descriptionTranslation: Translation? = null,
): ProductCollectionLocalizedDataEvent =
    createEvent(PREPACK_TRANSLATIONS, productCollectionToken to localeKey) {
        ProductCollectionLocalizedDataEvent(
            version = 0L,
            localeKey = localeKey,
            brandToken = brandToken,
            parentToken = productCollectionToken,
            nameTranslation = nameTranslation,
            descriptionTranslation = descriptionTranslation,
        )
    }

fun ServiceEventFixture.createPrepackTranslations(
    vararg mappers: (event: ProductCollectionLocalizedDataEvent) -> ProductCollectionLocalizedDataEvent,
): List<ProductCollectionLocalizedDataEvent> {
    val event = ProductCollectionLocalizedDataEvent(
        version = 0L,
        localeKey = LocaleKey.ENGLISH,
        parentToken = "pc_dummy".toToken(),
        brandToken = "b_dummy".toToken(),
        nameTranslation = Translation("foo", Translation.State.PENDING, TranslationSource.AMAZON),
        descriptionTranslation = null,
    )

    return mappers.map { mapper ->
        createEvent(PREPACK_TRANSLATIONS, event.parentToken to event.localeKey) {
            mapper(event)
        }
    }
}

fun ServiceEventFixture.updatePrepackTranslation(
    productCollectionToken: Token<PREPACK>,
    localeKey: LocaleKey,
    eventModifier: (event: ProductCollectionLocalizedDataEvent) -> ProductCollectionLocalizedDataEvent,
): ProductCollectionLocalizedDataEvent {
    return updateEvent(PREPACK_TRANSLATIONS, productCollectionToken to localeKey, eventModifier)
}

/**
 * Returns all prepack events that contain the provided [productToken] in their items list.
 */
fun ServiceEventFixture.getPrepacksByProduct(
    productToken: Token<TokenType.PRODUCT>,
): List<ProductCollectionEvent> {
    return getEvents(PREPACKS).filter { event ->
        event.extraDataForCatalogSync?.items?.any { it.productToken == productToken } == true
    }
}

/**
 * Creates translations for all existing prepacks for the provided [localeKeys].
 * The translation text is generated by prefixing the original text with a locale-specific prefix.
 * E.g., for a prepack with name "Summer Pack" and localeKey "fr", the translated name will be "fr:Summer Pack".
 * The [brandCatalogLocale] is used to determine the locale prefix as the brand's locale does not have a prefix.
 */
fun ServiceEventFixture.translateAllPrepacks(localeKeys: Collection<LocaleKey>, brandCatalogLocale: LocaleKey) {
    val prepacks = getEvents(PREPACKS)
    for (prepack in prepacks) {
        for (localeKey in localeKeys) {
            val brandToken = prepack.brandToken
            val productCollectionToken = prepack.token

            val localePrefix = localeKey.getLocalePrefix(brandCatalogLocale)
            createPrepackTranslation(
                brandToken = brandToken,
                productCollectionToken = productCollectionToken,
                localeKey = localeKey,
                nameTranslation = Translation(
                    text = prepack.extraDataForCatalogSync!!.name.let { "$localePrefix$it" },
                    state = Translation.State.TRANSLATED,
                    source = TranslationSource.GPT4O_2408,
                ),
                descriptionTranslation = prepack.description?.let { description ->
                    Translation(
                        text = "$localePrefix$description",
                        state = Translation.State.TRANSLATED,
                        source = TranslationSource.GPT4O_2408,
                    )
                },
            )
        }
    }
}
