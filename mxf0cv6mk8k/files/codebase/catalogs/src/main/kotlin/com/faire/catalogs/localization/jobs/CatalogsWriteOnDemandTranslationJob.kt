package com.faire.catalogs.localization.jobs

import com.faire.common.Token
import com.faire.core.jobqueue.MqJob
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.TranslationSource

internal data class CatalogsWriteOnDemandTranslationJob(
    val field: LocalizableField,
    val entityToken: Token<*>,
    val sourceLocaleKey: LocaleKey,
    val targetLocaleKey: LocaleKey,
    val sourceHash: String,
    val translation: String,
    val translationSource: TranslationSource,
) : MqJob
