package com.faire.catalogs.products.localization

import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.localization.jobs.KickStartProductLocalizationJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.TRANSLATIONS)
@Singleton
internal class KickStartProductLocalizationJobHandler @Inject constructor(
    private val transactor: Transactor,
) : JobHandler<KickStartProductLocalizationJob> {
    override fun handle(job: KickStartProductLocalizationJob): JobRun {
        transactor.callPrimary { session ->
            val product = ProductQueries.findByToken(session, job.productToken)

            // Kick these localizedDatas to start getting translations for the product.
            val localizedData = product.getDataForOriginalLocale()
            if (localizedData != null) {
                session.update(localizedData)
            }

            for (customization in product.getCustomizationsIncludingInactive()) {
                customization.getDataForOriginalLocale()?.let { session.update(it) }
                for (allowedValue in customization.allAllowedValues) {
                    allowedValue.getDataForOriginalLocale()?.let { session.update(it) }
                }
            }
        }

        return JobRun.done()
    }
}
