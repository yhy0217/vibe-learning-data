package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toTokenOrNull
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.layout.persistence.LocalizedProductDataProvider.TranslationUpdate
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.translator.TranslationCompletedEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)
private val cachedProductFields = setOf(
    LocalizableField.PRODUCTS__NAME,
    LocalizableField.PRODUCTS__DESCRIPTION,
)

/**
 * Keeps layout's localized product cache fresh once a product's translations are served from the shared
 * Dynamo store.
 *
 * Layout replicates `products_localized_data` rows, so [ProductLocalizedDataEventConsumer] covers products
 * still reading from CRDB. Dynamo-backed products have no replicated row to change, and
 * [TranslationCompletedEvent] is the only signal that their name or description was translated.
 */
@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductTranslationCompletedEventConsumer @Inject constructor(
    private val localizedProductDataProvider: LocalizedProductDataProvider,
) : BatchEventConsumer<TranslationCompletedEvent> {

    override fun consumeBatch(events: List<TranslationCompletedEvent>) {
        val latestByField = mutableMapOf<ProductTranslationKey, TranslationCompletedEvent>()
        for (event in events) {
            if (event.field !in cachedProductFields) {
                continue
            }

            val productToken = event.rootEntityId.toTokenOrNull<PRODUCT>()
            if (productToken == null) {
                logger.warn("Translation completed cache refresh: invalid product token ${event.rootEntityId}")
                continue
            }

            // A batch can carry several translations of the same string; only the highest version is current.
            val key = ProductTranslationKey(productToken, event.locale, event.field)
            val previous = latestByField[key]
            if (previous == null || event.version > previous.version) {
                latestByField[key] = event
            }
        }
        if (latestByField.isEmpty()) {
            return
        }

        val updates = latestByField
            .entries
            .groupBy({ (key, _) -> key.productToken to key.localeKey }) { (key, event) -> key.field to event }
            .map { (productAndLocale, fieldEvents) ->
                val (productToken, localeKey) = productAndLocale
                val eventsByField = fieldEvents.toMap()
                TranslationUpdate(
                    productToken = productToken,
                    localeKey = localeKey,
                    name = eventsByField[LocalizableField.PRODUCTS__NAME]?.translatedText,
                    description = eventsByField[LocalizableField.PRODUCTS__DESCRIPTION]?.translatedText,
                )
            }

        localizedProductDataProvider.refreshTranslationsIfCached(updates)
    }

    private data class ProductTranslationKey(
        val productToken: Token<PRODUCT>,
        val localeKey: LocaleKey,
        val field: LocalizableField,
    )
}
