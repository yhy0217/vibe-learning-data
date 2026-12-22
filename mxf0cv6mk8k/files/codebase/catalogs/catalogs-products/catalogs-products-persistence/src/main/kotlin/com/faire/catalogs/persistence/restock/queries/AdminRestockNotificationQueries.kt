package com.faire.catalogs.persistence.restock.queries

import com.faire.catalogs.persistence.restock.entities.DbAdminRestockNotification
import com.faire.catalogs.persistence.restock.entities.DbAdminRestockNotificationTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnLockMode
import org.joda.time.DateTime

private const val PRODUCT_OPTION_TOKENS_CHUNK_SIZE = 100

object AdminRestockNotificationQueries : EntityQueries<DbAdminRestockNotification>(DbAdminRestockNotification::class.java) {
    fun findActiveByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbAdminRestockNotification> {
        return productOptionTokens.chunked(PRODUCT_OPTION_TOKENS_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnCriteria(DbAdminRestockNotificationTable) { notifications ->
                addIn(notifications.productOptionToken, chunk)
                addIsNull(notifications.completedAt)
            }.list()
        }
    }

    fun findActive(
        session: ReadSession,
        adminUserToken: Token<USER>,
        retailerToken: Token<RETAILER>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbAdminRestockNotification? {
        return session.createYawnCriteria(DbAdminRestockNotificationTable) { notifications ->
            addEq(notifications.adminUserToken, adminUserToken)
            addEq(notifications.retailerToken, retailerToken)
            addEq(notifications.productOptionToken, productOptionToken)
            addIsNull(notifications.completedAt)
        }.uniqueResult()
    }

    /**
     * Locks every active subscription of [adminUserToken] to [productOptionToken], so that concurrent notification jobs
     * for the same admin and option cannot both send.
     */
    fun findActiveForUpdate(
        session: WriteSession,
        adminUserToken: Token<USER>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): List<DbAdminRestockNotification> {
        return session.createYawnCriteria(DbAdminRestockNotificationTable) { notifications ->
            addEq(notifications.adminUserToken, adminUserToken)
            addEq(notifications.productOptionToken, productOptionToken)
            addIsNull(notifications.completedAt)
        }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE).list()
    }

    fun markComplete(
        session: WriteSession,
        notifications: Collection<DbAdminRestockNotification>,
        completedAt: DateTime,
    ) {
        for (notification in notifications) {
            notification.markComplete(completedAt)
            session.update(notification)
        }
    }
}
