package com.faire.catalogs.products.publish_readiness.service

import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductImageJoin
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.publish_readiness.RecomputeDraftPublishReadinessJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.getChangedPropertyNames
import com.faire.persistence.getOldPropertyValue
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostDeleteEvent
import org.hibernate.event.spi.PostDeleteEventListener
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val OPTION_PROPERTIES_THAT_CANNOT_CHANGE_READINESS = setOf(
    DbCatalogProductOption::states.name,
    DbCatalogProductOption::updatedAt.name,
    DbCatalogProductOption::version.name,
)

private class PendingProducts {
    val drafts = mutableSetOf<Token<PRODUCT>>()
    val leftDraft = mutableSetOf<Token<PRODUCT>>()
    val unknownLifecycle = mutableSetOf<Token<PRODUCT>>()

    fun isEmpty(): Boolean = drafts.isEmpty() && leftDraft.isEmpty() && unknownLifecycle.isEmpty()
}

private val pendingProducts: ThreadLocal<PendingProducts> = ThreadLocal()

/**
 * Publishes [RecomputeDraftPublishReadinessJob] when a write can change whether a draft passes publish validation:
 * the draft itself, its options, prices, images, attribute values or customizations. A product that stops being a
 * draft also gets a job, so its row is removed.
 *
 * Products are collected per transaction and published just before it commits. A product's own events say whether
 * it is a draft; for writes to its children, the drafts are found with one query at commit time. Option updates
 * that only change sale state skip that query, because inventory changes make them constantly on published products.
 * A draft still gets a job for them through the version bump they make to the product, which also covers child
 * entities not listed here.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class DraftPublishReadinessInputChangeListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val transactorProvider: Provider<Transactor>,
) : PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    override fun onPostInsert(event: PostInsertEvent) {
        when (val dbEntity = event.entity) {
            is DbCatalogProduct -> if (dbEntity.states.lifecycleState == DRAFT) track { drafts += dbEntity.token }
            else -> trackChildOf(dbEntity)
        }
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        when (val dbEntity = event.entity) {
            is DbCatalogProduct -> {
                val wasDraft = event.getOldPropertyValue(DbCatalogProduct::states)?.lifecycleState == DRAFT
                when {
                    dbEntity.states.lifecycleState == DRAFT -> track { drafts += dbEntity.token }
                    wasDraft -> track { leftDraft += dbEntity.token }
                }
            }
            is DbCatalogProductOption -> {
                val lifecycleChanged =
                    event.getOldPropertyValue(DbCatalogProductOption::states)?.lifecycleState !=
                        dbEntity.states.lifecycleState
                val otherInputChanged =
                    (event.getChangedPropertyNames() - OPTION_PROPERTIES_THAT_CANNOT_CHANGE_READINESS).isNotEmpty()
                if (lifecycleChanged || otherInputChanged) {
                    track { unknownLifecycle += dbEntity.productToken }
                }
            }
            else -> trackChildOf(dbEntity)
        }
    }

    override fun onPostDelete(event: PostDeleteEvent) {
        trackChildOf(event.entity)
    }

    private fun trackChildOf(dbEntity: Any) {
        val productToken = childProductToken(dbEntity) ?: return
        track { unknownLifecycle += productToken }
    }

    private fun childProductToken(dbEntity: Any): Token<PRODUCT>? = when (dbEntity) {
        is DbCatalogProductOption -> dbEntity.productToken
        is DbCatalogProductOptionPrice -> dbEntity.associatedProductToken
        is DbCatalogProductImageJoin -> dbEntity.productToken
        is DbCatalogProductTaxonomyAttributeValue -> dbEntity.productToken
        is DbCatalogProductCustomization -> dbEntity.productToken
        else -> null
    }

    private fun track(add: PendingProducts.() -> Unit) {
        val existing = pendingProducts.get()
        if (existing != null) {
            existing.add()
            return
        }

        val pending = PendingProducts()
        pendingProducts.set(pending)
        try {
            val session = transactorProvider.get().joinReadWrite()
                ?: error("POST_* event must run inside an active session")
            session.addPostRollbackTask { pendingProducts.remove() }
            session.addPreCommitTask { publishPending() }
        } catch (e: Exception) {
            pendingProducts.remove()
            throw e
        }
        pending.add()
    }

    private fun publishPending() {
        val pending = pendingProducts.get() ?: return
        pendingProducts.remove()
        if (pending.isEmpty()) return

        val unresolved = pending.unknownLifecycle - pending.drafts - pending.leftDraft
        val draftsAmongUnresolved = if (unresolved.isEmpty()) {
            setOf()
        } else {
            val session = transactorProvider.get().joinReadWrite()
                ?: error("pre-commit task must run inside an active session")
            ProductQueries.findDraftsByTokens(session, unresolved).mapToSet { it.token }
        }

        val jobs = (pending.drafts + pending.leftDraft + draftsAmongUnresolved)
            .map { RecomputeDraftPublishReadinessJob(productToken = it) }
        jobPublisherProvider.get().publishInBatch(jobs)
    }
}
