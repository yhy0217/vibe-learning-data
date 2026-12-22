package com.faire.product

import com.faire.carts.CartSetting.PRODUCT_VARIATION_MAP_EVENT_CONSUMER_BATCH_SIZE
import com.faire.carts.persistence.DbProductOptionLocalizedVariationFieldsTable
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobWithPublishAt
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
@TagProductArea(ProductArea.CART)
internal class ProductVariationMapEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
) : BatchEventConsumer<ProductVariationMapEvent> {
    override fun consumeBatch(events: List<ProductVariationMapEvent>) {
        val batchSize = settings.get(PRODUCT_VARIATION_MAP_EVENT_CONSUMER_BATCH_SIZE)
        val eventsByProductToken = events
            .asSequence()
            .groupBy { it.productToken }
            .mapValues { it.value.maxBy { event -> event.version } }
        val productTokensChunks = eventsByProductToken.keys.chunked(batchSize)
        for (productTokensChunk in productTokensChunks) {
            transactor.callPrimary { session ->
                val dbLocalizedVariationFields = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                    val po = join(fields.productOption)
                    addIn(po.productToken, productTokensChunk)
                }.list()
                for (dbLocalizedVariationField in dbLocalizedVariationFields) {
                    val eventVersion = eventsByProductToken.getValue(dbLocalizedVariationField.productOption.productToken).version
                    if (eventVersion > dbLocalizedVariationField.sourceVersion) {
                        dbLocalizedVariationField.sourceVersion = eventVersion
                        session.update(dbLocalizedVariationField)
                    }
                }
                val dbEntitiesByProductToken = dbLocalizedVariationFields.groupBy { it.productOption.productToken }
                val fetchVariationMapLocalizedDataJobs = productTokensChunk.mapNotNull { productToken ->
                    if (dbEntitiesByProductToken[productToken].isNullOrEmpty()) {
                        logger.warn { "No product option localized variation fields found for product token $productToken" }
                        return@mapNotNull null
                    }
                    val dbEntities = dbEntitiesByProductToken.getValue(productToken)
                    JobWithPublishAt(
                        job = FetchVariationMapLocalizedDataJob(
                            productToken,
                            dbEntities.mapToSet { it.cid.productOptionToken },
                            eventsByProductToken.getValue(productToken).version,
                        ),
                        publishAt = clock.currentDateTime().plusMinutes(5),
                    )
                }
                jobPublisher.delayedPublishInBatch(fetchVariationMapLocalizedDataJobs)
            }
        }
    }
}
