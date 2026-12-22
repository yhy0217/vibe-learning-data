package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.mapToSet
import com.faire.proto.shop_integration.preorder_sync.PreorderSyncSettingLimits
import com.faire.shop_integration.PreorderSignalSource as PreorderSignalSourceProto

private const val SIGNAL_SOURCES_FIELD = "preorderSignalSources"
private const val KEYWORDS_FIELD = "preorderSignalSources.preorderKeywords"

internal object PreorderSignalSourcesValidator {
    /**
     * Validates whichever preorder signal sources were sent and returns them as a set. An empty list is valid here;
     * whether at least one source is required depends on the sync mode and is checked by the caller. Each source
     * needs a source type, none can repeat, and keywords are required on the title, description, tags, and theme
     * template sources and not allowed on the others.
     */
    fun validate(
        preorderSignalSources: List<PreorderSignalSourceProto>,
        preorderSyncSettingLimits: PreorderSyncSettingLimits,
    ): Set<PreorderSignalSource> {
        val preorderSignals = preorderSignalSources.mapToSet { source ->
            validatePreorderSignalSource(source, preorderSyncSettingLimits)
        }
        if (preorderSignals.size != preorderSignalSources.size) {
            throw badRequest("Preorder signal sources must not repeat", fieldName = SIGNAL_SOURCES_FIELD)
        }
        return preorderSignals
    }

    private fun validatePreorderSignalSource(
        preorderSignalSource: PreorderSignalSourceProto,
        preorderSyncSettingLimits: PreorderSyncSettingLimits,
    ): PreorderSignalSource {
        val validatedPreorderSignal = validatePreorderSignalSourceType(preorderSignalSource.source)
        if (validatedPreorderSignal.usesKeywords) {
            validatePreorderSourceKeywords(preorderSignalSource.preorderKeywords, preorderSyncSettingLimits)
        } else if (preorderSignalSource.preorderKeywords.isNotEmpty()) {
            throw badRequest(
                message = "Keywords are only allowed on title, description, tags, and theme template signal sources",
                fieldName = KEYWORDS_FIELD,
            )
        }
        return validatedPreorderSignal
    }

    private fun validatePreorderSignalSourceType(
        source: PreorderSignalSourceProto.Source?,
    ): PreorderSignalSource = when (source) {
        null,
        PreorderSignalSourceProto.Source.SOURCE_UNKNOWN,
        -> throw badRequest("Every preorder signal source needs a source type", fieldName = SIGNAL_SOURCES_FIELD)
        PreorderSignalSourceProto.Source.PREORDER_APP -> PreorderSignalSource.PREORDER_APP
        PreorderSignalSourceProto.Source.TITLE -> PreorderSignalSource.TITLE
        PreorderSignalSourceProto.Source.DESCRIPTION -> PreorderSignalSource.DESCRIPTION
        PreorderSignalSourceProto.Source.TAGS -> PreorderSignalSource.TAGS
        PreorderSignalSourceProto.Source.THEME_TEMPLATE -> PreorderSignalSource.THEME_TEMPLATE
        PreorderSignalSourceProto.Source.OTHER -> PreorderSignalSource.OTHER
    }

    private fun validatePreorderSourceKeywords(
        keywords: List<String>,
        preorderSyncSettingLimits: PreorderSyncSettingLimits,
    ) {
        if (keywords.isEmpty()) {
            throw badRequest("Every keyword-based signal source needs at least one keyword", fieldName = KEYWORDS_FIELD)
        }
        val maxPreorderKeywordsPerSignal = preorderSyncSettingLimits.maxPreorderKeywordsPerSignal!!
        if (keywords.size > maxPreorderKeywordsPerSignal) {
            throw badRequest(
                message = "At most $maxPreorderKeywordsPerSignal keywords are allowed per signal source",
                fieldName = KEYWORDS_FIELD,
            )
        }
        val maxPreorderKeywordLength = preorderSyncSettingLimits.maxPreorderKeywordLength!!
        val trimmedKeywords = keywords.map { keyword -> keyword.trim() }
        if (trimmedKeywords.any { keyword -> keyword.isEmpty() }) {
            throw badRequest("Keywords must not be blank", fieldName = KEYWORDS_FIELD)
        }
        if (trimmedKeywords.any { keyword -> keyword.length > maxPreorderKeywordLength }) {
            throw badRequest(
                message = "Keywords must be at most $maxPreorderKeywordLength characters",
                fieldName = KEYWORDS_FIELD,
            )
        }
        if (trimmedKeywords.distinctBy { keyword -> keyword.lowercase() }.size != trimmedKeywords.size) {
            throw badRequest("Keywords must not repeat within a signal source", fieldName = KEYWORDS_FIELD)
        }
    }
}
