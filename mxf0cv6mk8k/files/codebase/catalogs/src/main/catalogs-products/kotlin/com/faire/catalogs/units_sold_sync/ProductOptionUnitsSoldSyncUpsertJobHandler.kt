package com.faire.catalogs.units_sold_sync

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.catalogs.persistence.queries.ProductOptionUnitsSoldQueries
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

private val logger = Logger.getLogger(ProductArea.INVENTORY)

@DataSciencePublishedJob
internal data class ProductOptionUnitsSoldSyncUpsertJob(
    val unitsSoldRecords: List<UnitsSoldRecord>,
) : MqJob

internal data class UnitsSoldRecord(
    val productOptionToken: String,
    val unitsSold7d: Long,
    val unitsSold30d: Long,
    /** Present when the DS pipeline includes 90-day units sold; omitted in older messages for backward compatibility. */
    val unitsSold90d: Long? = null,
)

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class ProductOptionUnitsSoldSyncUpsertJobHandler @Inject constructor(
    private val transactor: Transactor,
) : JobHandler<ProductOptionUnitsSoldSyncUpsertJob> {
    override fun handle(job: ProductOptionUnitsSoldSyncUpsertJob): JobRun {
        transactor.callPrimary { session ->
            for (record in job.unitsSoldRecords) {
                val productOptionToken = record.productOptionToken.toToken<PRODUCT_OPTION>()
                val existing = ProductOptionUnitsSoldQueries.findByTokenOrNull(
                    session = session,
                    token = productOptionToken,
                )
                if (existing != null) {
                    existing.unitsSold7d = record.unitsSold7d
                    existing.unitsSold30d = record.unitsSold30d
                    val units90d = record.unitsSold90d
                    if (units90d != null) {
                        existing.unitsSold90d = units90d
                    }
                    session.update(existing)
                } else {
                    val created = DbCatalogProductOptionUnitsSold(
                        productOptionToken = productOptionToken,
                        unitsSold7d = record.unitsSold7d,
                        unitsSold30d = record.unitsSold30d,
                        unitsSold90d = record.unitsSold90d ?: 0L,
                    )
                    session.save(created)
                }
            }
        }

        logger.info(
            message = "Units sold sync job successfully finished",
            metadata = mapOf(
                "Product option tokens" to job.unitsSoldRecords.map { it.productOptionToken },
            ),
        )
        return JobRun.done()
    }
}
