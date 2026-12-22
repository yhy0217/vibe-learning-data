package com.faire.carts.replication

import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbRetailerTable
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.eventStreamName
import com.faire.core.retrofit.RetrofitResult
import com.faire.core.retrofit.safeExecute
import com.faire.entities.InternalEntityServiceApi
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.retailers.RetailerEvent
import com.faire.retailers.internal_service.FetchEntitiesData
import com.faire.retailers.internal_service.FetchEntitiesRequest
import com.faire.retailers.internal_service.FetchEntitiesResponse
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.common.proto.Token as TokenProto

/**
 * Checks if the products and product options are replicated to the cart's replica database. If not, it fetches them
 * from [InternalEntityServiceApi] and publishes the events to the cart's consumer synchronously.
 */
@Singleton
class EnsureRetailerReplicationService @Inject internal constructor(
    private val transactor: Transactor,
    private val internalEntityServiceApi: InternalEntityServiceApi,
    private val retailerEventConsumer: RetailerEventConsumer,
    private val gson: Gson,
) {

    fun checkAndForceRetailerReplicationForCart(cartToken: Token<CART>) {
        val retailerToken = transactor.callReplicaReadOnly { session ->
            CartQueries.findByToken(session, cartToken).retailerToken
        } ?: return

        checkAndForceRetailerReplication(setOf(retailerToken))
    }

    /**
     * This method is private since it's only caller is checkAndForceRetailerReplicationForCart
     * In the future this can be made public if others need to call it.
     */
    private fun checkAndForceRetailerReplication(retailerTokens: Set<Token<RETAILER>>) {
        if (retailerTokens.isEmpty()) {
            return
        }

        val missingRetailerTokens = transactor.callReplicaReadOnly { session ->
            val existingRetailerTokens = session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
                addIn(retailers.token, retailerTokens)
                project(retailers.token)
            }.set()

            retailerTokens.minus(existingRetailerTokens)
        }

        if (missingRetailerTokens.isNotEmpty()) {
            fetchRetailers(missingRetailerTokens)
        }
    }

    private fun fetchRetailers(
        retailerTokens: Set<Token<RETAILER>>,
    ) {
        val entitiesData = retailerTokens.map { retailerToken ->
            FetchEntitiesData(
                token = retailerToken.id,
                fetchRelatedEntitiesType = listOf(TokenProto.Type.RETAILER),
            )
        }
        val response = fetchFromSourceOfTruth(FetchEntitiesRequest(entitiesData = entitiesData))

        if (response.success != null) {
            val entities = response.success!!.entities
            val events = entities.filter { eventStreamName(RetailerEvent::class.java).streamName == it.entityStreamName }
                .map { gson.fromJson(it.entityJson, RetailerEvent::class.java) }
            if (events.isNotEmpty()) {
                retailerEventConsumer.consumeBatch(events)
            }
        }
    }

    private fun fetchFromSourceOfTruth(
        fetchRequest: FetchEntitiesRequest,
    ): RetrofitResult<FetchEntitiesResponse, String> {
        return internalEntityServiceApi.getInternalEntities(fetchRequest).safeExecute()
    }
}
