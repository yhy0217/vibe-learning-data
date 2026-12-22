package com.faire.catalogs.localization.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableField

@TagProductArea(ProductArea.TRANSLATIONS)
internal data class CatalogsUpdateMachineTranslatedEnglishFieldJob(
    val productToken: Token<PRODUCT>,
    val field: LocalizableField,
    val translatedText: String,
    val version: Long,
) : MqJob
