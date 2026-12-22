package com.faire.catalogs.gmv_sync

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmv
import com.faire.catalogs.persistence.queries.CatalogProductOptionGmvQueries
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.collections.mapOf

private val logger = Logger.getLogger(ProductArea.PRODUCT_PURCHASABILITY)

/*
    ETL is configured to batch the records before publishing
    thus #records should never exceed exactly 1000 per configuration
 */
@DataSciencePublishedJob
internal data class ProductOptionGmvSyncUpsertJob(
    val optionTokenToGmvRecords: List<GmvRecord>,
) : MqJob

internal data class GmvRecord(
    val productOptionToken: String,
    val last180DayGmv: Double,
    /** Present when the DS pipeline includes 30-day GMV; omitted in older messages for backward compatibility. */
    val last30DayGmv: Double? = null,
)

@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class ProductOptionGmvSyncUpsertJobHandler @Inject constructor(
    private val transactor: Transactor,
) : JobHandler<ProductOptionGmvSyncUpsertJob> {
    override fun handle(job: ProductOptionGmvSyncUpsertJob): JobRun {
        transactor.callPrimary { session ->
            for (record in job.optionTokenToGmvRecords) {
                val productOptionToken = record.productOptionToken.toToken<PRODUCT_OPTION>()
                val dbCatalogProductOptionGmv = CatalogProductOptionGmvQueries.getGmvByProductOptionToken(
                    session = session,
                    productOptionToken = productOptionToken,
                )
                if (dbCatalogProductOptionGmv != null) {
                    dbCatalogProductOptionGmv.last180DGmv = record.last180DayGmv
                    val gmv30d = record.last30DayGmv
                    if (gmv30d != null) {
                        dbCatalogProductOptionGmv.last30DGmv = gmv30d
                    }
                    session.update(dbCatalogProductOptionGmv)
                } else {
                    val dbCatalogProductOptionGmv = DbCatalogProductOptionGmv(
                        productOptionToken = productOptionToken,
                        last180DGmv = record.last180DayGmv,
                        last30DGmv = record.last30DayGmv ?: 0.0,
                    )
                    session.save(dbCatalogProductOptionGmv)
                }
            }
        }

        logger.info(
            message = "GMV sync job successfully finished: refreshed GMV for brands",
            metadata = mapOf(
                "Product option tokens" to job.optionTokenToGmvRecords.map { it.productOptionToken },
            ),
        )
        return JobRun.done()
    }
}
