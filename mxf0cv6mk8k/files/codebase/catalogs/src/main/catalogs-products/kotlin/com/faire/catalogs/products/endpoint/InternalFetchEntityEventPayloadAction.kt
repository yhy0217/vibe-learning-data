package com.faire.catalogs.products.endpoint

import com.faire.api.requireRequest
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.catalogs.proto.CatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.eventStreamName
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.CartsAccess
import com.faire.misk.authentication.ShopIntegrationAccess
import com.faire.persistence.Transactor
import com.faire.retailers.internal_service.EntitiesResponse
import com.faire.retailers.internal_service.FetchEntitiesRequest
import com.faire.retailers.internal_service.FetchEntitiesResponse
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import com.faire.common.proto.Token as TokenProto

private val PERMITTED_ENTITY_TYPES = setOf(
    TokenProto.Type.PRODUCT,
    TokenProto.Type.PRODUCT_OPTION,
    TokenProto.Type.INVENTORY_LOCATION,
)

@Singleton
@TagProductArea(ProductArea.INTERNAL_API_PRODUCTS)
internal class InternalFetchEntityEventPayloadAction @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val gson: Gson,
) : WebAction, CatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer {

    @BackendAccess
    @CartsAccess
    @ShopIntegrationAccess
    @LogRequest
    override fun InternalFetchEntityEventPayload(request: FetchEntitiesRequest): FetchEntitiesResponse {
        val allEntityTypes = request.entitiesData.asSequence().flatMap { it.fetchRelatedEntitiesType }.distinct()
        requireRequest(allEntityTypes.all { it in PERMITTED_ENTITY_TYPES }) {
            "Only products, product options and inventory locations are supported to be read from catalogs."
        }

        val entities = request.entitiesData.asSequence()
            .flatMap { data -> data.fetchRelatedEntitiesType.map { it to data } }
            .groupBy(keySelector = { (tokenType, _) -> tokenType }, valueTransform = { (_, data) -> data })
            .entries
            .flatMap { (tokenType, datas) ->
                val tokens = datas.asSequence().mapNotNullToSet { it.token }
                when (tokenType) {
                    TokenProto.Type.PRODUCT -> tokens.asSequence().mapNotNull { getProductEventPayload(it.toToken()) }
                    TokenProto.Type.PRODUCT_OPTION -> {
                        val tokensByType = tokens.groupBy { TokenType.from(it) }
                        getProductOptionEventPayloads(
                            productOptionTokens = tokensByType[PRODUCT_OPTION].orEmpty()
                                .mapToSet { it.toToken<PRODUCT_OPTION>() },
                            productTokens = tokensByType[PRODUCT].orEmpty()
                                .mapToSet { it.toToken<PRODUCT>() },
                        )
                    }
                    TokenProto.Type.INVENTORY_LOCATION -> getInventoryLocationEventPayloads(
                        brandTokens = tokens.filter { TokenType.from(it) == BRAND }.mapToSet { it.toToken<BRAND>() },
                    )
                    else -> sequenceOf<EntitiesResponse>()
                }
            }

        return FetchEntitiesResponse(entities = entities)
    }

    private fun getProductEventPayload(token: Token<PRODUCT>): EntitiesResponse? {
        val productEvent = getProductEvent(token) ?: return null
        return EntitiesResponse(
            entityStreamName = eventStreamName(ProductEvent::class.java).streamName,
            entityJson = gson.toJson(productEvent),
        )
    }

    private fun getProductOptionEventPayloads(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        productTokens: Set<Token<PRODUCT>>,
    ): Sequence<EntitiesResponse> {
        val productOptionEvents = getProductOptionEvents(productOptionTokens, productTokens)
        val entityStreamName = eventStreamName(ProductOptionEvent::class.java).streamName
        return productOptionEvents.map { event ->
            EntitiesResponse(
                entityStreamName = entityStreamName,
                entityJson = gson.toJson(event),
            )
        }
    }

    private fun getInventoryLocationEventPayloads(brandTokens: Set<Token<BRAND>>): Sequence<EntitiesResponse> {
        if (brandTokens.isEmpty()) {
            return emptySequence()
        }
        val events = transactor.callPrimaryReadOnly { session ->
            InventoryLocationQueries.findByBrandTokens(session, brandTokens).map { it.getEvent(wireAdapter) }
        }
        val entityStreamName = eventStreamName(InventoryLocationEvent::class.java).streamName
        return events.asSequence().map { event ->
            EntitiesResponse(
                entityStreamName = entityStreamName,
                entityJson = gson.toJson(event),
            )
        }
    }

    private fun getProductEvent(token: Token<PRODUCT>): ProductEvent? {
        return transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByTokenOrNull(session, token)
            dbProduct?.getEvent(wireAdapter)
        }
    }

    private fun getProductOptionEvents(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        productTokens: Set<Token<PRODUCT>>,
    ): Sequence<ProductOptionEvent> {
        val directlyRequestedEvents = productOptionTokens.asSequence()
            .chunked(ProductOptionQueries.maxNumbersOfTokensPerQuery()) {
                transactor.callPrimaryReadOnly { session ->
                    val dbProductOptions = ProductOptionQueries.findByTokens(session, it)
                    dbProductOptions.map { it.getEvent(wireAdapter) }
                }
            }
            .flatten()

        val relatedEvents = productTokens.asSequence()
            .chunked(ProductOptionQueries.maxNumbersOfTokensPerQuery()) {
                transactor.callPrimaryReadOnly { session ->
                    val dbProductOptions = ProductOptionQueries.findByProductTokens(session, it)
                    dbProductOptions.map { it.getEvent(wireAdapter) }
                }
            }
            .flatten()

        return (directlyRequestedEvents + relatedEvents).distinctBy { it.token }
    }
}
