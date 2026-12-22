package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.queries.ProductVariationMapQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DbTranslation
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataResponse
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataResponse.Translation
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides localization data for variation maps. This is used to power fetching of localizated data for replicated
 * entity data.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCTS)
internal class LocalProductVariationMapLocalizeDataFetcher @Inject constructor(
    private val transactor: Transactor,
) {
    fun getProductVariationMapLocalizedData(
        productToken: Token<PRODUCT>,
        version: Long,
    ): InternalGetProductVariationLocalizedDataResponse {
        return transactor.callPrimaryReadOnly { session ->
            val dbVariationMap = ProductVariationMapQueries.singleByProductToken(session, productToken)

            // In order to avoid unnecessary bumps in the product model, we avoid fetching content
            // assuming we will eventually get the latest version requested.
            val entryData = if (dbVariationMap.version == version) {
                dbVariationMap.entries.map { entry ->
                    InternalGetProductVariationLocalizedDataResponse.Entry(
                        name = entry.name.normalizedName,
                        translations = entry.localizedData.map { convertTranslation(session, it.nameTranslation) },
                        values = entry.valueEntries.map { value ->
                            InternalGetProductVariationLocalizedDataResponse.EntryValue(
                                value_ = value.value,
                                translations = value.localizedData.map { localizedData ->
                                    convertTranslation(
                                        session,
                                        localizedData.valueTranslation,
                                    )
                                },
                            )
                        },
                    )
                }
            } else {
                listOf()
            }

            InternalGetProductVariationLocalizedDataResponse(
                productToken = productToken.id,
                version = dbVariationMap.version,
                entries = entryData,
            )
        }
    }

    private fun convertTranslation(session: ReadSession, dbTranslation: DbTranslation): Translation {
        return Translation(
            localeKey = dbTranslation.localeKey.toProto(),
            state = when (dbTranslation.state) {
                State.PENDING -> Translation.State.PENDING
                State.TRANSLATED -> Translation.State.TRANSLATED
                State.DIRTY -> Translation.State.DIRTY
            },
            source = when (dbTranslation.source) {
                TranslationSource.USER -> Translation.Source.USER
                TranslationSource.AMAZON -> Translation.Source.AMAZON
                TranslationSource.TRANSLATOR -> Translation.Source.TRANSLATOR
                TranslationSource.OVERRIDE -> Translation.Source.OVERRIDE
                TranslationSource.FAKE -> Translation.Source.FAKE
                TranslationSource.GPT4O_2408 -> Translation.Source.GPT4O_2408
                TranslationSource.GPT41_MINI -> Translation.Source.GPT41_MINI
                TranslationSource.GPT5_MINI -> Translation.Source.GPT5_MINI
                TranslationSource.DEPRECATED -> Translation.Source.DEPRECATED
            },
            text = dbTranslation.text,
        )
    }
}
