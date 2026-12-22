package com.faire.catalogs.product_change_history.api

import org.hibernate.Session

/**
 * Lets the owner of a [ProductChangeHistoryLoggedEntity] veto change history recording for a specific entity
 * instance. An entity is recorded only if every bound filter returns true.
 */
interface ProductChangeHistoryLoggingFilter {
    fun shouldLog(session: Session, entity: Any): Boolean
}
