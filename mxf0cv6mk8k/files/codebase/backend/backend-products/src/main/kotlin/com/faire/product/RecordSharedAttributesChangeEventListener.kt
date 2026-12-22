// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.brand.BrandQueries
import com.faire.connected_users.RecordSharedUserAttributeJob
import com.faire.core.jobqueue.JobPublisher
import com.faire.localization.LocaleKey
import com.faire.persistence.TransactionManager
import com.faire.persistence.WriteSession
import com.faire.persistence.haveColumnsChanged
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister
import kotlin.concurrent.getOrSet

private val SENSITIVE_PROPERTIES = setOf(
    DbBackendProduct::images.name,
)
private val changedProducts: ThreadLocal<MutableSet<DbBackendProduct>> = ThreadLocal()

@Singleton
internal class RecordSharedAttributesChangeEventListener @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val transactionManager: TransactionManager,
) : PostUpdateEventListener, PostInsertEventListener {
    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = false

    override fun onPostInsert(event: PostInsertEvent) {
        val obj = event.entity
        if (obj is DbBackendProduct) {
            addToNotifyQueue(obj)
        }
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        when (val obj = event.entity) {
            is DbBackendProduct -> {
                if (event.haveColumnsChanged(SENSITIVE_PROPERTIES)) {
                    addToNotifyQueue(obj)
                }
            }
            is DbBackendProduct.DbLocalizedData -> {
                if (obj.localeKey != LocaleKey.ENGLISH) {
                    return
                }

                // We can't use changed properties here because the property is not changed, only a filed inside it
                addToNotifyQueue(obj.product)
            }
        }
    }

    @Suppress("MustHaveTypedSessionWithDbEntity")
    private fun addToNotifyQueue(product: DbBackendProduct) {
        val objects = changedProducts.getOrSet { mutableSetOf() }
        val firstIdentified = objects.isEmpty()

        objects.add(product)

        if (firstIdentified) {
            val session = transactionManager.joinReadWrite()!!
            session.addPreCommitTask {
                publishAll()
                changedProducts.remove()
            }
            session.addPostRollbackTask {
                changedProducts.remove()
            }
        }
    }

    private fun publishAll() {
        val session = transactionManager.joinReadWrite()!!

        for (product in changedProducts.get()) {
            publish(session, product)
        }
    }

    private fun publish(session: WriteSession, product: DbBackendProduct) {
        val ownerUserId = BrandQueries.findOwnerUserId(session, product.brandToken)
        if (ownerUserId != null) {
            jobPublisher.publish(
                RecordSharedUserAttributeJob.forProductSource(
                    userId = ownerUserId,
                    productId = product.id,
                ),
            )
        }
    }
}
