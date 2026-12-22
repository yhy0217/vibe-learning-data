package com.faire.catalogs.localization.jobs

import com.faire.common.Token
import com.faire.core.jobqueue.MqJob
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField

/**
 * Re-translates an on-demand Amazon translation with a higher-quality model over the full source text.
 *
 * [sourceHash] and [sourceLocaleKey] are those of the Amazon translation it follows, so the job can drop itself
 * before paying for the model call when the brand has edited the source since.
 */
internal data class CatalogsOnDemandTranslationRefinementJob(
    val field: LocalizableField,
    val entityToken: Token<*>,
    val sourceLocaleKey: LocaleKey,
    val targetLocaleKey: LocaleKey,
    val sourceHash: String,
) : MqJob
