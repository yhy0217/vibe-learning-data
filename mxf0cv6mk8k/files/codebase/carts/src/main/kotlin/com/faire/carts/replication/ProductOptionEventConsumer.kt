package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProductCollectionItemTable
import com.faire.carts.persistence.DbProductOption
import com.faire.carts.persistence.DbProductOptionFlattened
import com.faire.carts.persistence.DbProductOptionFlattenedTable
import com.faire.carts.persistence.DbProductOptionTable
import com.faire.carts.persistence.DbProductPrepackFlattenedTable
import com.faire.carts.v2.CartPrepackStructure
import com.faire.carts.v2.CartProductOption
import com.faire.carts.v2.CartsCartProductLoader
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnLockMode
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class ProductOptionEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val dbProductOptionFlattenedFactory: DbProductOptionFlattened.Factory,
    private val wireAdapter: WireAdapter,
    private val cartsCartProductLoader: CartsCartProductLoader,
) : BatchReplicatedExposedEntityEventConsumer<DbProductOption, ProductOptionEvent, PRODUCT_OPTION>() {
    override fun updateEntities(events: Map<Token<PRODUCT_OPTION>, ProductOptionEvent>) {
        val productOptionTokenToBestImage = events.mapValues { (_, event) -> event.bestImage }

        transactor.callPrimary { session ->
            // Calling this inside of the open transaction, in order to use a single transaction, for both DbProductOption and
            // DbProductOptionFlattened.
            super.updateEntities(events)

            // Store flattened version of DbProductOption
            val dbProductOptions = events
                .keys
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                        addIn(productOptions.token, chunk)
                    }.list()
                }
            val productOptionsFlattened = dbProductOptions.map { dbProductOption ->
                dbProductOption.toCartProductOption(
                    wireAdapter = wireAdapter,
                    bestImage = productOptionTokenToBestImage.getValue(dbProductOption.token),
                )
            }

            storeFlattened(session, productOptionsFlattened)
            restoreMissingPrepackMembers(session, dbProductOptions)
        }

        // The event is what changes an option's variations, so it is what makes a cached style key wrong.
        // Unlike the display cache, nothing else invalidates this one: translations cannot change a key.
        cartsCartProductLoader.invalidateStyleKeyCache(events.keys)

        val images = events.values.mapNotNull { it.bestImage }.distinctBy { it.token }
        if (images.isNotEmpty()) {
            jobPublisher.publish(MaybeCreateImageJob(images = images, skipProductOptionTokens = events.keys))
        }
    }

    private fun restoreMissingPrepackMembers(session: WriteSession, dbProductOptions: Collection<DbProductOption>) {
        val productTokensByOptionToken = dbProductOptions.associateBy({ it.token }, { it.productToken })
        val itemsByPrepackToken = productTokensByOptionToken.keys.asSequence()
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProductCollectionItemTable) { items ->
                    addIn(items.productOptionToken, chunk)
                }.list()
            }
            .groupBy { it.productCollectionToken }
        if (itemsByPrepackToken.isEmpty()) return

        val dbFlattenedPrepacks = itemsByPrepackToken.keys.asSequence()
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProductPrepackFlattenedTable) { prepacks ->
                    addIn(prepacks.token, chunk)
                }.list()
            }
        for (dbFlattened in dbFlattenedPrepacks) {
            val structure = dbFlattened.cartPrepackStructure
            val storedItemTokens = structure.items.mapToSet { it.token }
            val missingItems = itemsByPrepackToken.getValue(dbFlattened.token).filter { it.token !in storedItemTokens }
            if (missingItems.isEmpty()) continue

            dbFlattened.cartPrepackStructure = structure.copy(
                items = structure.items + missingItems.map { item ->
                    val productOptionToken = checkNotNull(item.productOptionToken)
                    CartPrepackStructure.Item(
                        token = item.token,
                        productOptionToken = productOptionToken,
                        productToken = productTokensByOptionToken.getValue(productOptionToken),
                        quantityPerPack = item.quantity,
                    )
                },
            )
            session.update(dbFlattened)
        }
    }

    private fun storeFlattened(
        session: WriteSession,
        productOptionsFlattened: Collection<CartProductOption>,
    ) {
        val productOptionTokens = productOptionsFlattened.map { it.token }
        val dbProductOptionsFlattened = session.createYawnCriteria(DbProductOptionFlattenedTable) { productOptionsFlattened ->
            addIn(productOptionsFlattened.token, productOptionTokens)
        }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE).list().associateBy { it.token }

        for (productOption in productOptionsFlattened) {
            val productOptionToken = productOption.token

            val dbProductOptionFlattened = dbProductOptionsFlattened[productOptionToken]
            if (dbProductOptionFlattened != null) {
                dbProductOptionFlattened.cartProductOptionFlattened = productOption
                session.update(dbProductOptionFlattened)
            } else {
                dbProductOptionFlattenedFactory.create(
                    session = session,
                    productOptionToken = productOptionToken,
                    productOptionFlattened = productOption,
                )
            }
        }
    }
}
