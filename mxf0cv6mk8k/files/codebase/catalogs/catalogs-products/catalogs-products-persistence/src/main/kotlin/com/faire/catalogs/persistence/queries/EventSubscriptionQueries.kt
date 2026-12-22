package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogEventSubscriptionsMetricsTable
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.replicated.entities.DbCatalogEventSubscription
import com.faire.catalogs.persistence.replicated.entities.DbCatalogEventSubscriptionTable
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.EventSubscriptionType
import com.faire.proto.data.Product
import com.faire.yawn.Yawn
import com.faire.yawn.YawnTableDef
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections

object EventSubscriptionQueries {
    fun getByWatchedTokenAndRecipients(
        session: ReadSession,
        eventType: EventSubscriptionType,
        watchedToken: EventSubscriptionToken,
        recipientTokens: Set<EventSubscriptionRecipient>,
    ): List<DbCatalogEventSubscription> {
        return session.createYawnCriteria(DbCatalogEventSubscriptionTable) { subscription ->
            addIn(subscription.eventType, eventType)
            addIn(subscription.watchedToken, watchedToken.toToken())
            addIsNull(subscription.completedAt)
            addEq(subscription.deletedByRecipient, false)
            addIn(subscription.recipientIdentifier, recipientTokens.map { it.toToken() })
        }.list()
    }

    fun incompleteSubscriptionCountByProductOptionTokens(
        session: ReadSession,
        eventType: EventSubscriptionType,
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Long> {
        return session.createYawnProjectedCriteria(DbCatalogEventSubscriptionTable) { subscription ->
            addEq(subscription.eventType, eventType)
            addIn(subscription.watchedToken, productOptionTokens)
            addIsNull(subscription.completedAt)
            addEq(subscription.deletedByRecipient, false)
            project(
                EventSubscriptionQueries_EventIdentifierByCountProjection.create(
                    YawnProjections.groupBy(subscription.watchedToken),
                    YawnProjections.count(subscription.id),
                ),
            )
        }.list()
            .associate { queryResult ->
                queryResult.watchedToken.id.toToken<PRODUCT_OPTION>() to queryResult.count
            }
    }

    fun getUniqueSubscribedUsersCountByBrand(
        session: ReadSession,
        brandToken: Token<TokenType.BRAND>,
    ): Long {
        val productOptionTokensWithSubscriptions =
            Yawn.createProjectedDetachedCriteria(DbCatalogEventSubscriptionsMetricsTable) { metrics ->
                addEq(metrics.brandToken, brandToken)
                addGt(metrics.backInStockSubscriptionsCount, 0L)
                project(metrics.productOptionToken)
            }

        val productOptionTokensSubquery =
            Yawn.createProjectedDetachedCriteria(DbCatalogProductOptionTable) { catalogProductOption ->
                addEq(catalogProductOption.brandToken, brandToken)
                addEq(catalogProductOption.states.lifecycleState, Product.LifecycleState.PUBLISHED)
                addEq(catalogProductOption.brandAvailability, Product.BrandAvailability.OUT_OF_STOCK)
                addEq(catalogProductOption.states.state, Product.State.SALES_PAUSED)
                addIn(catalogProductOption.token, productOptionTokensWithSubscriptions)
                project(catalogProductOption.token)
            }

        return session.createYawnProjectedCriteria(DbCatalogEventSubscriptionTable) { catalogEventSubscription ->
            @Suppress("UNCHECKED_CAST")
            val watchedTokenColumn = catalogEventSubscription.watchedToken as
                YawnTableDef<DbCatalogEventSubscription, DbCatalogEventSubscription>
                    .ColumnDef<Token<PRODUCT_OPTION>>

            addIn(watchedTokenColumn, productOptionTokensSubquery)
            addEq(catalogEventSubscription.eventType, EventSubscriptionType.BACK_IN_STOCK)
            addIsNull(catalogEventSubscription.completedAt)
            addEq(catalogEventSubscription.deletedByRecipient, false)

            project(YawnProjections.countDistinct(catalogEventSubscription.recipientIdentifier))
        }.uniqueResult() ?: 0L
    }

    @YawnProjection
    data class EventIdentifierByCount(
        val watchedToken: Token<*>,
        val count: Long,
    )
}

data class EventSubscriptionToken(
    val productToken: Token<PRODUCT>? = null,
    val productOptionToken: Token<PRODUCT_OPTION>? = null,
) {
    init {
        require((productToken != null) xor (productOptionToken != null)) {
            "Exactly one of productToken or productOptionToken must be non-null"
        }
    }

    fun toToken(): Token<*> = productToken ?: productOptionToken!!
}

data class EventSubscriptionRecipient(
    val userToken: Token<USER>? = null,
    val retailerToken: Token<RETAILER>? = null,
) {
    init {
        require((userToken != null) xor (retailerToken != null)) {
            "Exactly one of userToken or retailerToken must be non-null"
        }
    }

    fun toToken(): Token<*> = userToken ?: retailerToken!!
}
