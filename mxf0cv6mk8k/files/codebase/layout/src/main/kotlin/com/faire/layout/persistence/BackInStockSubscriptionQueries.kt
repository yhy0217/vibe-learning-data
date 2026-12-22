package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

internal object BackInStockSubscriptionQueries {
    fun getSubscriptions(
        session: ReadSession,
        recipientIdentifier: String,
        eventIdentifiers: Collection<String>,
    ): List<DbBackInStockSubscription> {
        return session.createYawnCriteria(DbBackInStockSubscriptionTable) { subscriptions ->
            addEq(subscriptions.cid.recipientIdentifier, recipientIdentifier)
            addIn(subscriptions.cid.eventIdentifier, eventIdentifiers)
        }.list()
    }

    fun getActivelySubscribedProductOptions(
        session: ReadSession,
        userToken: Token<USER>,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Set<Token<PRODUCT_OPTION>> {
        if (productOptionTokens.isEmpty()) return setOf()

        return session.createYawnProjectedCriteria(DbBackInStockSubscriptionTable) { subscriptions ->
            addEq(subscriptions.cid.recipientIdentifier, userToken.id)
            addIn(subscriptions.cid.eventIdentifier, productOptionTokens.map { it.id })
            addEq(subscriptions.active, true)
            project(subscriptions.cid.eventIdentifier)
        }.list().mapToSet { it.toToken<PRODUCT_OPTION>() }
    }
}
