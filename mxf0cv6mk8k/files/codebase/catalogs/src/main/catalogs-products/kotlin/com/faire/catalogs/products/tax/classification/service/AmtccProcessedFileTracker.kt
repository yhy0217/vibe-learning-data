package com.faire.catalogs.products.tax.classification.service

import com.faire.catalogs.persistence.tax.entities.DbAmtccProcessedFile
import com.faire.catalogs.persistence.tax.queries.AmtccProcessedFileQueries
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AmtccProcessedFileTracker @Inject constructor(
    private val transactor: Transactor,
    private val factory: DbAmtccProcessedFile.Factory,
) {
    fun isProcessed(filename: String): Boolean {
        return transactor.callPrimary { session ->
            AmtccProcessedFileQueries.existsByFilename(session, filename)
        }
    }

    fun markProcessed(filename: String) {
        transactor.callPrimary { session ->
            factory.create(session, filename)
        }
    }
}
