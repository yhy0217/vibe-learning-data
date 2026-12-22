package com.faire.catalogs.products.certifications

import com.faire.catalogs.products.certifications.service.ProductCertificationsUpdater
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductCertificationType
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCTS)

/**
 * Job to remove USMCA certification from a specific product.
 *
 * This job is typically published when a product's madeInCountry changes
 * from a USMCA-eligible country to a non-USMCA-eligible country.
 */
internal data class RemoveProductUSMCACertificationJob(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.PRODUCTS)
internal class RemoveProductUSMCACertificationJobHandler @Inject constructor(
    private val productCertificationsUpdater: ProductCertificationsUpdater,
) : JobHandler<RemoveProductUSMCACertificationJob> {

    override fun handle(job: RemoveProductUSMCACertificationJob): JobRun {
        logger.info(
            "Removing USMCA certification for product ${job.productToken} due to madeInCountry change",
        )

        productCertificationsUpdater.removeSingleCertification(
            productToken = job.productToken,
            certification = ProductCertificationType.USMCA,
        )

        return JobRun.done()
    }
}
