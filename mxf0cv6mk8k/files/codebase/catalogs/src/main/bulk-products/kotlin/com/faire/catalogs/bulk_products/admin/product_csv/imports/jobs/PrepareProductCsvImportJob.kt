package com.faire.catalogs.bulk_products.admin.product_csv.imports.jobs

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.MqJob
import com.faire.core.session.seedMap
import com.faire.localization.LocaleKey
import com.google.inject.Key

data class PrepareProductCsvImportJob(
    val brandToken: String,
    val fileName: String,
    val uploaderUserToken: String,
    val submittedByUserToken: Token<USER>?,
) : MqJob {
    override fun seedMap(): Map<Key<*>, Any> {
        // For now, all bulk product imports are in English
        return LocaleKey.ENGLISH.seedMap()
    }
}
