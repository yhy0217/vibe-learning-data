package com.faire.catalogs.products.preorder.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob
import com.faire.core.session.seedMap
import com.faire.localization.LocaleKey
import com.google.inject.Key

/**
 * A job to deactivate products that have expired pre order dates
 */
internal data class ExpiredProductPreorderDateJob(
    val brandToken: Token<BRAND>,
    val productTokens: List<Token<PRODUCT>>,
    val localeKey: LocaleKey?,
) : MqJob {
    override fun seedMap(): Map<Key<*>, Any> {
        return (localeKey ?: LocaleKey.ENGLISH).seedMap()
    }
}
