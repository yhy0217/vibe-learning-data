package com.faire.catalogs.persistence.queries

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransitionTable
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_INVENTORY_STATUS_TRANSITION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

object ProductInventoryStatusTransitionQueries :
    EntityWithTokenQueries<DbProductInventoryStatusTransition, PRODUCT_INVENTORY_STATUS_TRANSITION>(
        DbProductInventoryStatusTransition::class.java,
    ) {

    fun findPendingByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int,
    ): List<DbProductInventoryStatusTransition> {
        return session.createYawnCriteria(DbProductInventoryStatusTransitionTable) { transitions ->
            addEq(transitions.brandToken, brandToken)
            addIsNull(transitions.notifiedAt)
            orderAsc(transitions.createdAt)
            orderAsc(transitions.token)
        }.maxResults(maxResults).list()
    }

    fun singleOrNullLatestNotifiedAtByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        reasons: Collection<ProductInventoryStatusTransitionReason>,
    ): DateTime? {
        return session.createYawnProjectedCriteria(DbProductInventoryStatusTransitionTable) { transitions ->
            addEq(transitions.brandToken, brandToken)
            addIn(transitions.reason, reasons)
            addIsNotNull(transitions.notifiedAt)
            project(YawnProjections.max(transitions.notifiedAt))
        }.uniqueResult()
    }

    fun findNotifiedProductStatusesByBrandTokenSince(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
        toStatuses: Collection<ProductInventoryStatus>,
        reasons: Collection<ProductInventoryStatusTransitionReason>,
        notifiedSince: DateTime,
        maxResults: Int,
    ): Set<Pair<Token<PRODUCT>, ProductInventoryStatus>> {
        if (productTokens.isEmpty() || toStatuses.isEmpty()) {
            return setOf()
        }
        return session.createYawnProjectedCriteria(DbProductInventoryStatusTransitionTable) { transitions ->
            addEq(transitions.brandToken, brandToken)
            addIn(transitions.productToken, productTokens)
            addIn(transitions.toStatus, toStatuses)
            addIn(transitions.reason, reasons)
            addGe(transitions.notifiedAt, notifiedSince)
            orderDesc(transitions.notifiedAt)
            project(YawnProjections.pair(transitions.productToken, transitions.toStatus))
        }.maxResults(maxResults).set()
    }

    fun existsNotifiedByBrandTokenBefore(
        session: ReadSession,
        brandToken: Token<BRAND>,
        reasons: Collection<ProductInventoryStatusTransitionReason>,
        notifiedBefore: DateTime,
    ): Boolean {
        if (reasons.isEmpty()) {
            return false
        }
        return session.createYawnProjectedCriteria(DbProductInventoryStatusTransitionTable) { transitions ->
            addEq(transitions.brandToken, brandToken)
            addIn(transitions.reason, reasons)
            addIsNotNull(transitions.notifiedAt)
            addLt(transitions.notifiedAt, notifiedBefore)
            project(transitions.token)
        }.first() != null
    }
}
