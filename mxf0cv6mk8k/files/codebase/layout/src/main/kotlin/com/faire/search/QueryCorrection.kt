package com.faire.search

import com.faire.localization.StringTranslator
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QuerySpellCheckResponse
import com.faire.proto.data.QueryTransformationResult.QueryTransformationType

internal data class QueryCorrection(
    val query: String,
    val source: QueryTransformationType,
) {
    fun toQuerySpellCheckResponse(escapeHatchPrefix: String): QuerySpellCheckResponse {
        return QuerySpellCheckResponse(
            escapeHatchPrefix = escapeHatchPrefix,
            spellCorrectedQuery = query,
        )
    }
}

internal fun ProcessQueryTextResponse.toQueryCorrection(): QueryCorrection? {
    val transformations = queryTransformationResults.associateBy { it.queryTransformationType }
    val normalizedQuery = processedQueryTexts?.normalizedQuery ?: return null
    val normalizedBaseline = transformations[QueryTransformationType.NORMALIZATION_DEFAULT]?.queryText ?: return null
    val spellCheckedQuery = transformations[QueryTransformationType.SPELL_CHECK]?.queryText
    val rewrittenQuery = transformations[QueryTransformationType.QUERY_REWRITE]?.queryText
    if ((spellCheckedQuery == null && rewrittenQuery == null) || normalizedQuery == normalizedBaseline) return null

    val rewriteInput = spellCheckedQuery ?: normalizedBaseline
    val source = if (rewrittenQuery != null && rewrittenQuery != rewriteInput) {
        QueryTransformationType.QUERY_REWRITE
    } else {
        QueryTransformationType.SPELL_CHECK
    }
    return QueryCorrection(
        query = normalizedQuery,
        source = source,
    )
}

internal fun StringTranslator.queryCorrectionEscapeHatchPrefix(): String {
    return "${get("layout.server_driven_ui.spell_check.escape_hatch_prefix")} "
}
