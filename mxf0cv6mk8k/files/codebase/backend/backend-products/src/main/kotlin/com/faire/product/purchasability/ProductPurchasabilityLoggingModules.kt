package com.faire.product.purchasability

import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

object ProductPurchasabilityWriterModule : KAbstractModule() {
    override fun configure() {
        bind<LogProductPurchasabilityKinesisWriter>().to<RealLogProductPurchasabilityKinesisWriter>()
    }
}

object ProductPurchasabilityListenerModule : KAbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<LogProductPurchasabilityEventListener>(EventType.POST_UPDATE, EventType.POST_INSERT)
            }
        })
    }
}

object ProductPurchasabilityRecorderModule : KAbstractModule() {
    override fun configure() {
        install(
            FirehoseRecorderModule<
                LogProductPurchasabilityKinesisWriter.ProductPurchasabilityLog,
                ProductPurchasabilityLogKinesisRecorder,
                >(),
        )
    }
}

object LogProductPurchasabilityJobModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<LogProductPurchasabilityJob>()
                .queueName("log-product-purchasability")
                .jobPriority(JobPriority.EXTRA_LOW)
                .handlerClass<LogProductPurchasabilityJobHandler>()
                .defaultConsumerCount(20)
                .buildModule(),
        )
    }
}
