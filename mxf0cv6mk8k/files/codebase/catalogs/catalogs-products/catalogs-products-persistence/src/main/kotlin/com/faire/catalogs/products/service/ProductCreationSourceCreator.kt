package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProductCreationSource
import com.faire.catalogs.persistence.queries.ProductCreationSourceQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.metrics.MetricLabel
import com.faire.metrics.MetricsClient
import com.faire.metrics.addProductAreaLabels
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.product.ProductMetricLabels
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * This class abstracts the way a product creation source is created across services such that
 * each service needs to implement and bind a ProductCreationSourceManager.
 */
@Singleton
internal class ProductCreationSourceCreator @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val metricsClient: MetricsClient,
    private val dbProductCreationSourceFactory: DbCatalogProductCreationSource.Factory,
) {
    fun maybeCreateProductCreationSourceIfNotExists(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        createdAt: DateTime?,
        source: ProductCreationSource,
    ) {
        transactor.callPrimary { session ->
            // It's possible that we're re-processing this event; only create it if it doesn't already exist
            if (ProductCreationSourceQueries.existsByProductToken(session, productToken)) {
                return@callPrimary
            }

            dbProductCreationSourceFactory.create(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                createdAt = createdAt ?: clock.currentDateTime(),
                source = source,
            )
            metricsClient.incrementCounter(
                identifier = ProductMetricLabels.PRODUCT_CREATION_COUNT_COUNTER,
                labels = mutableListOf<MetricLabel>().apply {
                    addAll(ProductMetricLabels.forProductCreatedSource(source))
                    addProductAreaLabels(ProductAreaTagProvider.of(ProductArea.PRODUCTS))
                },
            )
        }
    }
}
