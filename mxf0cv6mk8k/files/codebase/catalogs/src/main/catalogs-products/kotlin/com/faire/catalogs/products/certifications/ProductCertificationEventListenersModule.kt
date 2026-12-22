package com.faire.catalogs.products.certifications

import com.faire.catalogs.products.certifications.service.ProductMadeInCountryChangeEventListener
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.persistence.HibernateModule
import com.google.inject.AbstractModule
import org.hibernate.event.spi.EventType

internal class ProductCertificationEventListenersModule : AbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<ProductMadeInCountryChangeEventListener>(EventType.POST_UPDATE)
            }
        })

        install(
            AmazonSqsQueueConfig
                .builder<RemoveProductUSMCACertificationJob>()
                .queueName("product-remove-usmca-certification")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .handlerClass<RemoveProductUSMCACertificationJobHandler>()
                .buildModule(),
        )
    }
}
