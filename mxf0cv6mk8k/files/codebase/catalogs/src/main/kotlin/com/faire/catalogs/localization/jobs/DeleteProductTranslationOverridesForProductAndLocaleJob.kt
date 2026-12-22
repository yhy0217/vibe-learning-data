package com.faire.catalogs.localization.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob
import com.faire.localization.LocaleKey

internal data class DeleteProductTranslationOverridesForProductAndLocaleJob(
    val productToken: Token<PRODUCT>,
    val localeKey: LocaleKey,
) : MqJob
