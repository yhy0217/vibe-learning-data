package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProductOptionVariationTable
import com.faire.carts.v2.CartsCartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.translator.TranslationCompletedEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

/**
 * Drops cart's composed product option display fields when a variation value translation completes.
 *
 * The cached value is the **already composed** style name, so it sits above the translation cache inside
 * [com.faire.core.localization.persistence.LocalizationDataAccessor] and that cache's invalidation-on-write never
 * reaches it. Without this consumer a completed translation would not surface in carts until the one-day TTL expired.
 *
 * Affected options are found by `value_localizable_string_id` on the replicated variations table, which carries an
 * index on that column for this query.
 *
 * Only [LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE] is handled. Entry names feed ordering only, and
 * ordering runs on source text, so translating a name cannot change any composed value.
 */
@Singleton
@TagProductArea(ProductArea.CART)
internal class CartsVariationTranslationCompletedEventConsumer @Inject constructor(
    private val transactor: Transactor,
    private val cartsCartProductLoader: CartsCartProductLoader,
) : BatchEventConsumer<TranslationCompletedEvent> {
    override fun consumeBatch(events: List<TranslationCompletedEvent>) {
        val valueTranslations = events.filter {
            it.field == LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE
        }
        if (valueTranslations.isEmpty()) {
            return
        }

        val stringIdsByLocale: Map<LocaleKey, Set<LocalizableStringIdentifier>> = valueTranslations
            .map { event -> event.localizableStringId.let { event.locale to it } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, stringIds) -> stringIds.toSet() }

        for ((localeKey, stringIds) in stringIdsByLocale) {
            val productOptionTokens = transactor.callPrimaryReadOnly { session ->
                getProductOptionTokens(session, stringIds)
            }
            if (productOptionTokens.isEmpty()) {
                continue
            }

            cartsCartProductLoader.invalidateLocalizedVariationFieldsCache(
                productOptionTokens = productOptionTokens,
                localeKey = localeKey,
            )
        }
    }

    private fun getProductOptionTokens(
        session: ReadSession,
        stringIds: Set<LocalizableStringIdentifier>,
    ): Set<Token<PRODUCT_OPTION>> {
        return stringIds
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session
                    .createYawnProjectedCriteria(DbProductOptionVariationTable) { variations ->
                        addIn(variations.valueLocalizableStringId, chunk)

                        project(variations.cid.productOptionToken)
                    }
                    .list()
            }
            .toSet()
    }
}
