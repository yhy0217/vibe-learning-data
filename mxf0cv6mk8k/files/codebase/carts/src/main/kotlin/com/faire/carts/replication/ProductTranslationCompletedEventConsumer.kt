package com.faire.carts.replication

import com.faire.carts.v2.CartsCartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toTokenOrNull
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.translator.TranslationCompletedEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

/**
 * Keeps cached cart product names in step with the Dynamo localization store.
 *
 * The event carries the translated text and is published only after the write is accepted -- both publishers check
 * [com.faire.localization.TranslationWriteResult] first -- so the payload is what Dynamo holds and the cache can be
 * updated directly. Refreshing rather than invalidating means a translation landing never costs a reader a cache miss.
 */
@Singleton
@TagProductArea(ProductArea.CART)
internal class ProductTranslationCompletedEventConsumer @Inject constructor(
    private val cartsCartProductLoader: CartsCartProductLoader,
) : BatchEventConsumer<TranslationCompletedEvent> {
    override fun consumeBatch(events: List<TranslationCompletedEvent>) {
        val latestByProductAndLocale = mutableMapOf<Pair<Token<PRODUCT>, LocaleKey>, TranslationCompletedEvent>()
        val invalidProductIds = mutableListOf<String>()

        for (event in events) {
            if (event.field != LocalizableField.PRODUCTS__NAME) {
                continue
            }

            val productToken = event.rootEntityId.toTokenOrNull<PRODUCT>()
            if (productToken == null) {
                invalidProductIds += event.rootEntityId
                continue
            }

            // A batch can hold several translations of the same name; only the newest is worth caching. Ordering
            // across batches is already handled by the event sharding on rootEntityId.
            //
            // Equal versions take the later event: the Dynamo write accepts a write at the version already stored, so
            // the same source version can be translated twice and the second text is what Dynamo holds.
            val key = productToken to event.locale
            val winner = latestByProductAndLocale[key]
            if (winner == null || event.version >= winner.version) {
                latestByProductAndLocale[key] = event
            }
        }

        if (invalidProductIds.isNotEmpty()) {
            logger.warn(
                "Translation completed events carried root entity ids that are not product tokens",
                mapOf(
                    "invalidProductIds" to invalidProductIds.joinToString(","),
                    "invalidProductIdCount" to invalidProductIds.size,
                ),
            )
        }

        cartsCartProductLoader.refreshLocalizedProductNamesIfCached(
            latestByProductAndLocale.mapValues { (_, event) -> event.translatedText },
        )
    }
}
