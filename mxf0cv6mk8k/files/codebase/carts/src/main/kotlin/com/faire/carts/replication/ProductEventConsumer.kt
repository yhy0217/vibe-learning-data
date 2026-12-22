package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProduct
import com.faire.carts.persistence.DbProductCustomizationContentHash
import com.faire.carts.persistence.DbProductFlattened
import com.faire.carts.persistence.DbProductFlattenedTable
import com.faire.carts.persistence.DbProductTable
import com.faire.carts.persistence.ProductCustomizationContentHashQueries
import com.faire.carts.v2.CartProduct
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class ProductEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val wireAdapter: WireAdapter,
    private val dbProductFlattenedFactory: DbProductFlattened.Factory,
    private val jobHandler: UpdateHasAvailableProductJobHandler,
) : BatchReplicatedExposedEntityEventConsumer<DbProduct, ProductEvent, PRODUCT>() {

    override fun updateEntities(events: Map<Token<PRODUCT>, ProductEvent>) {
        transactor.callPrimary { session ->
            // Calling this inside of the open transaction, in order to use a single transaction, for both DbProduct and
            // DbProductFlattened.
            super.updateEntities(events)

            // Store flattened version of DbProduct
            val dbProducts = events
                .keys
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    session.createYawnCriteria(DbProductTable) { product ->
                        addIn(product.token, chunk)
                    }
                        .list()
                }

            val productsFlattened = dbProducts.map { dbProduct ->
                val event = events.getValue(dbProduct.token)
                dbProduct.toCartProduct(
                    wireAdapter,
                    bestImage = event.bestImage,
                    images = event.images,
                )
            }

            storeFlattened(session, productsFlattened)
            storeContentHashes(
                session = session,
                appliedEvents = dbProducts.mapNotNull { dbProduct ->
                    events[dbProduct.token]?.takeIf { it.version == dbProduct.sourceVersion }
                },
            )
        }

        val images = events.values.mapNotNull { it.bestImage }.distinctBy { it.token }
        if (images.isNotEmpty()) {
            jobPublisher.publish(MaybeCreateImageJob(images = images, skipProductTokens = events.keys))
        }

        val brandTokens = events.values.mapNotNullToSet { it.brandToken }
        for (brandToken in brandTokens) {
            if (jobHandler.canPublish(brandToken)) {
                jobPublisher.publish(UpdateHasAvailableProductJob(brandToken = brandToken))
            }
        }
    }

    private fun storeFlattened(
        session: WriteSession,
        productsFlattened: Collection<CartProduct>,
    ) {
        val dbProductsFlattened = session.createYawnCriteria(DbProductFlattenedTable) { product ->
            addIn(product.token, productsFlattened.map { it.token })
        }
            .list()
            .associateBy { it.token }

        for (product in productsFlattened) {
            val productToken = product.token
            val dbProductFlattened = dbProductsFlattened[productToken]
            if (dbProductFlattened != null) {
                dbProductFlattened.cartProductFlattened = product
                session.update(dbProductFlattened)
            } else {
                dbProductFlattenedFactory.create(session, productToken, product)
            }
        }
    }

    private fun storeContentHashes(session: WriteSession, appliedEvents: Collection<ProductEvent>) {
        val contentHashesByToken = appliedEvents
            .flatMap { it.customizations }
            .mapNotNull { customization -> customization.contentHash?.let { customization.token to it } }
            .toMap()
        if (contentHashesByToken.isEmpty()) return

        val existingByToken = ProductCustomizationContentHashQueries
            .findByProductCustomizationTokens(session, contentHashesByToken.keys)
            .associateBy { it.productCustomizationToken }

        for ((productCustomizationToken, contentHash) in contentHashesByToken) {
            val existing = existingByToken[productCustomizationToken]
            if (existing == null) {
                session.save(DbProductCustomizationContentHash.create(productCustomizationToken, contentHash))
            } else if (existing.contentHash != contentHash) {
                existing.contentHash = contentHash
                session.update(existing)
            }
        }
    }
}
