package com.faire.catalogs.product_change_history.service

import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.persistence.AfterSaveEntityListener
import com.faire.persistence.DbEntity
import com.faire.persistence.UpdateEntityListener
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.SharedSessionContract
import java.util.WeakHashMap

/**
 * Captures Product Change History attribution when a caller marks an entity changed.
 *
 * Hibernate emits Product Change History rows during flush, but flushes can be intentionally delayed until a caller
 * needs settled database state. Recording the source at `session.update`/`session.save` time keeps attribution tied to
 * the mutation instead of depending on the ambient context still being active when Hibernate eventually flushes.
 *
 * The lookup intentionally uses Hibernate session and managed-entity identity: the same `WriteSession.hibernateSession()`
 * instance that marked the entity dirty is later exposed as the flush event session, and Hibernate passes the same
 * managed entity instance to the post-insert/update listener.
 */
@Singleton
internal class ProductChangeHistoryChangeSourceRecorder @Inject constructor(
    private val productChangeSourceContext: ProductChangeSourceContext,
) : UpdateEntityListener, AfterSaveEntityListener {
    private val changeSourcesBySession = ThreadLocal.withInitial {
        WeakHashMap<SharedSessionContract, WeakHashMap<Any, ProductCreationSource>>()
    }

    override fun beforeUpdate(session: WriteSession, entity: DbEntity) {
        recordChangeSource(session = session, entity = entity)
    }

    override fun afterSave(session: WriteSession, entity: DbEntity) {
        recordChangeSource(session = session, entity = entity)
    }

    fun changeSourceFor(session: SharedSessionContract, entity: Any): ProductCreationSource? {
        return changeSourcesBySession.get()[session]?.get(entity)
    }

    private fun recordChangeSource(session: WriteSession, entity: DbEntity) {
        if (!entity.javaClass.isProductChangeHistoryLoggedEntity()) return

        val changeSourcesByEntity = changeSourcesBySession.get().getOrPut(session.hibernateSession()) { WeakHashMap() }
        val changeSource = productChangeSourceContext.get()
        if (changeSource == null) {
            changeSourcesByEntity.remove(entity)
        } else {
            changeSourcesByEntity[entity] = changeSource
        }
    }
}
