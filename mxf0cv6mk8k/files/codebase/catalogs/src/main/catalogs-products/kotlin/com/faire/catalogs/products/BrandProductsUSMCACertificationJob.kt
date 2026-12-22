package com.faire.catalogs.products

import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.replicated.entities.DbProductCertification
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.ProductCertificationType
import com.faire.taxes.USMCAConstants.USMCA_COUNTRIES
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

internal data class BrandProductsUSMCACertificationJob(
    val brandToken: Token<BRAND>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class BrandProductsUSMCACertificationJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val dbProductCertificationFactory: DbProductCertification.Factory,
) : JobHandler<BrandProductsUSMCACertificationJob> {
    override fun handle(job: BrandProductsUSMCACertificationJob): JobRun {
        val brandProductsTokensToCertify = transactor.callPrimary { session ->
            session.createYawnProjectedCriteria(DbCatalogProductTable) { product ->
                addEq(product.brandToken, job.brandToken)
                addIn(product.madeInCountry, USMCA_COUNTRIES)
                project(product.token)
            }.list()
        }

        for (batch in brandProductsTokensToCertify.chunked(100)) {
            transactor.callPrimary { session ->
                dbProductCertificationFactory.bulkCertifyByType(session, batch, ProductCertificationType.USMCA)
            }
        }

        logger.info(
            "USMCA bulk certification completed for brand: ${job.brandToken}. " +
                "${brandProductsTokensToCertify.size} products certified as USMCA compliant.",
        )

        return JobRun.done()
    }
}
