package com.faire.catalogs.products.localization.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.localization.jobs.KickStartProductLocalizationJob
import com.faire.catalogs.products.service.CatalogsProductLifecycleStateChangeListener
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.TRANSLATIONS)
@Singleton
internal class KickStartProductLocalizationLifecycleStateChangeListener @Inject constructor(
    private val jobPublisher: JobPublisher,
) : CatalogsProductLifecycleStateChangeListener {
    override fun onProductFirstPublished(session: WriteSession, dbProduct: DbCatalogProduct) {
        jobPublisher.publish(KickStartProductLocalizationJob(dbProduct.token))
    }
}
