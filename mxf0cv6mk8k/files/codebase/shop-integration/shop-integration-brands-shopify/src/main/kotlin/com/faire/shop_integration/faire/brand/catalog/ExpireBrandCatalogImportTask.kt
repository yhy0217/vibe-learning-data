package com.faire.shop_integration.faire.brand.catalog

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.catalog.ExpireBrandCatalogImportTask.Companion.BRAND_CATALOG_IMPORT_EXPIRE_THRESHOLD
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

/**
 * Automatically expires unfinished brand catalog imports that are older than the
 * [BRAND_CATALOG_IMPORT_EXPIRE_THRESHOLD].
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ExpireBrandCatalogImportTask @Inject internal constructor(
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
) : Task {
    override fun doWork() {
        transactor.callPrimaryReadOnly { session ->
            val dbImportsToExpire = BrandCatalogImportQueries.findAllUnfinishedImportsBeforeAt(
                session = session,
                beforeAt = clock.currentDateTime().minus(BRAND_CATALOG_IMPORT_EXPIRE_THRESHOLD),
                maxResults = 100,
            )
            jobPublisher.publishInBatch(
                dbImportsToExpire.map { dbImport ->
                    ExpireBrandCatalogImportJob(
                        identifierToken = dbImport.brand_link.token,
                        importToken = dbImport.token,
                    )
                },
            )
        }
    }

    companion object {
        val BRAND_CATALOG_IMPORT_EXPIRE_THRESHOLD: Duration = Duration.standardDays(7)
    }
}
