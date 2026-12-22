package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.Event
import com.faire.core.event.eventStreamName
import com.faire.core.http.safeExecute
import com.faire.proto.measurements.Measurements
import com.faire.retailers.internal_service.EntitiesResponse
import com.faire.retailers.internal_service.FetchEntitiesData
import com.faire.retailers.internal_service.FetchEntitiesRequest
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.common.proto.Token as TokenProto

@Singleton
internal class FaireProductOptionMeasurementsFetcher @Inject constructor(
    private val catalogsRPCClient: CatalogsRPCServiceClient,
    private val gson: Gson,
) {
    fun fetch(faireProductToken: Token<PRODUCT>): Map<Token<PRODUCT_OPTION>, Measurements>? {
        val entities = catalogsRPCClient.InternalFetchEntityEventPayload().safeExecute(
            FetchEntitiesRequest(
                entitiesData = listOf(
                    FetchEntitiesData(
                        token = faireProductToken.id,
                        fetchRelatedEntitiesType = listOf(TokenProto.Type.PRODUCT, TokenProto.Type.PRODUCT_OPTION),
                    ),
                ),
            ),
        ) { _, e -> throw e }.entities

        if (entities.none { it.isStreamOf(ProductEvent::class.java) }) {
            return null
        }

        return entities
            .filter { it.isStreamOf(ProductOptionEvent::class.java) }
            .map { gson.fromJson(it.entityJson, ProductOptionEvent::class.java) }
            .mapNotNull { event -> event.physicalMeasurements?.let { event.token to it } }
            .toMap()
    }

    private fun EntitiesResponse.isStreamOf(eventClass: Class<out Event>): Boolean =
        entityStreamName == eventStreamName(eventClass).streamName
}
