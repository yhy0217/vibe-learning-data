package com.faire.catalogs.products.localization.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * Triggered by a product being first published. The handler calls [com.faire.persistence.WriteSession.update] on the
 * localized data to try and get ahead of translations. This is a best-effort job and should not be relied upon to
 * trigger translations.
 */
@TagProductArea(ProductArea.TRANSLATIONS)
internal data class KickStartProductLocalizationJob(
    val productToken: Token<PRODUCT>,
) : MqJob
