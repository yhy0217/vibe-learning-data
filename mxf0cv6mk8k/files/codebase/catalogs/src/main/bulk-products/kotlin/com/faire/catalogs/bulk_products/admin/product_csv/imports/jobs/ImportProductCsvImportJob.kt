package com.faire.catalogs.bulk_products.admin.product_csv.imports.jobs

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowParseData
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJob
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.MqJob
import com.faire.core.session.seedMap
import com.faire.csv.rows.ParsedRow
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.google.inject.Key

internal data class ImportProductCsvImportJob(
    val jobId: Id<DbCatalogsProductCsvImportJob>,
    val brandToken: String,
    val fileName: String,
    val uploaderUserToken: String,
    val submittedByUserToken: Token<USER>?,
    val totalGroups: Long,
    val rows: List<ParsedRow<ProductRowParseData>>,
) : MqJob {
    override fun seedMap(): Map<Key<*>, Any> {
        // For now, all bulk product imports are in English
        return LocaleKey.ENGLISH.seedMap()
    }
}
