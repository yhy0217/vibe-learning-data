package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.product_listing_quality.service.ListingQualityLifecycleStateChangeListener
import com.faire.catalogs.product_listing_quality.service.ProductUpdateRecommendationListener
import com.faire.catalogs.product_listing_quality.service.content_suggestions.ListingQualityProductChangeEvent
import com.faire.catalogs.product_listing_quality.service.content_suggestions.ListingQualityProductChangeKinesisRecorder
import com.faire.catalogs.product_listing_quality.service.content_suggestions.ProductContentChangeEventListener
import com.faire.catalogs.products.service.CatalogsProductLifecycleStateChangeListener
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

internal object ListingQualityLifecycleModule : KAbstractModule() {
    override fun configure() {
        bindSet<CatalogsProductLifecycleStateChangeListener> {
            to<ListingQualityLifecycleStateChangeListener>()
        }

        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<ProductUpdateRecommendationListener>(
                    EventType.POST_UPDATE,
                )
                bindListener<ProductContentChangeEventListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                )
            }
        })

        install(
            FirehoseRecorderModule<
                ListingQualityProductChangeEvent,
                ListingQualityProductChangeKinesisRecorder,
                >(),
        )
    }
}
