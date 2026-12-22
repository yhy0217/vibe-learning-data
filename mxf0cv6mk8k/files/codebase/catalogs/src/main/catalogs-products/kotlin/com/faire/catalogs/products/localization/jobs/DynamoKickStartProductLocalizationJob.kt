package com.faire.catalogs.products.localization.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRequiresOptInForTest
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.seedMap
import com.faire.localization.LocaleKey
import com.google.inject.Key

/**
 * Triggered by a product being first published when the Dynamo-backed localization path is
 * enabled. The handler enqueues translation requests directly for the product and each
 * customization — no Hibernate writes, no version bumps. Best-effort: don't rely on this to
 * guarantee translations.
 */
@TagProductArea(ProductArea.TRANSLATIONS)
@JobRequiresOptInForTest(JobRequiresOptInForTest.Category.TRANSLATIONS)
internal data class DynamoKickStartProductLocalizationJob(
    val productToken: Token<PRODUCT>,
    val currentUserLocaleKey: LocaleKey?,
) : MqJob {
    override fun seedMap(): Map<Key<*>, Any> = currentUserLocaleKey?.seedMap() ?: mapOf()
}
