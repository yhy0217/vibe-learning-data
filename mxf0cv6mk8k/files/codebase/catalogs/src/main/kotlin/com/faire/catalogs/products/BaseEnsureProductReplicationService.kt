package com.faire.catalogs.products

import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumer
import com.faire.core.event.Event
import com.faire.core.event.eventStreamName
import com.faire.core.logging.Logger
import com.faire.retailers.internal_service.EntitiesResponse
import com.faire.retailers.internal_service.FetchEntitiesData
import com.faire.retailers.internal_service.FetchEntitiesRequest
import com.faire.retailers.internal_service.FetchEntitiesResponse
import com.faire.yawn.project.YawnProjection
import com.google.gson.Gson
import jakarta.inject.Inject
import kotlin.reflect.KClass
import com.faire.common.proto.Token as TokenProto
import com.faire.core.http.safeExecute as safeExecuteGrpc

/**
 * Checks if the products and product options are replicated to the local database. If not, it fetches them
 * from `monolith` and/or `catalogs` and forces the service to consume the replication events synchronously.
 */
abstract class BaseEnsureProductReplicationService<
    PEC : BatchEventConsumer<ProductEvent>,
    POEC : BatchEventConsumer<ProductOptionEvent>,
    >(
    private val logger: Logger,
) {

    @Inject
    private lateinit var catalogsRPCClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var productEventConsumer: PEC

    @Inject
    private lateinit var productOptionEventConsumer: POEC

    @Inject
    private lateinit var gson: Gson

    /**
     * Implementations should return both product options and their products that exist locally
     */
    protected abstract fun getLocalProductAndProductOptions(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Set<ProductAndProductOptionJoined>

    /**
     * Filter to the locally _existing_ product tokens.
     */
    protected abstract fun filterLocalProducts(
        productTokens: Set<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>>

    /**
     * Called when product tokens are fetched from the source of truth.
     */
    protected open fun onProductTokensReplicated(productTokens: Set<Token<PRODUCT>>): Unit = Unit

    protected open fun onProductOptionTokensReplicated(pairs: Set<Pair<Token<PRODUCT_OPTION>, Token<PRODUCT>>>): Unit =
        Unit

    protected fun checkAndReplicateProductsAndOptionsImpl(
        productTokens: Set<Token<PRODUCT>>,
        throwOnFailure: Boolean,
    ) {
        if (productTokens.isEmpty()) {
            return
        }

        val (fetchedProductEvents, fetchedProductOptionEvents) = fetchEntityEvents(
            fetchRequest = FetchEntitiesRequest(
                entitiesData = productTokens.map { productToken ->
                    FetchEntitiesData(
                        token = productToken.id,
                        fetchRelatedEntitiesType = listOf(
                            TokenProto.Type.PRODUCT,
                            TokenProto.Type.PRODUCT_OPTION,
                        ),
                    )
                },
            ),
            throwOnFailure = throwOnFailure,
        )

        consumeEvents(fetchedProductEvents, productEventConsumer)
        onProductTokensReplicated(fetchedProductEvents.mapToSet { it.token })

        consumeEvents(fetchedProductOptionEvents, productOptionEventConsumer)
        onProductOptionTokensReplicated(fetchedProductOptionEvents.mapToSet { it.token to it.productToken })
    }

    /**
     * Checks if the product options are replicated to the local database. If not, it fetches them and their associated
     * products.
     *
     * @param productOptionTokens The product option tokens to fetch.
     * @param throwOnFailure If true, throws an exception if a remote fetch is required and fails.
     */
    protected fun checkAndReplicateProductOptionsImpl(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        throwOnFailure: Boolean,
    ) {
        if (productOptionTokens.isEmpty()) {
            return
        }

        val (missingProducts, missingProductsOptions) = findProductsAndProductOptionsMissingLocally(productOptionTokens)

        val (fetchedProductEvents, fetchedProductOptionEvents) = fetchFromSourceOfTruth(
            productTokens = missingProducts,
            productOptionTokens = missingProductsOptions,
            throwOnFailure = throwOnFailure,
        )

        // This order is important, as productOptions depend on products
        consumeEvents(fetchedProductEvents, productEventConsumer)
        onProductTokensReplicated(fetchedProductEvents.mapToSet { it.token })

        consumeEvents(fetchedProductOptionEvents, productOptionEventConsumer)
        onProductOptionTokensReplicated(fetchedProductOptionEvents.mapToSet { it.token to it.productToken })
    }

    /**
     * Checks if the products are replicated to the local database. If not, it fetches them.
     *
     * @param productTokens The product tokens to fetch.
     * @param throwOnFailure If true, throws an exception if a remote fetch is required and fails.
     */
    protected fun checkAndReplicateProductsImpl(productTokens: Set<Token<PRODUCT>>, throwOnFailure: Boolean) {
        if (productTokens.isEmpty()) {
            return
        }

        val existingProductTokens = filterLocalProducts(productTokens)
        val missingProductTokens = productTokens - existingProductTokens

        val (fetchedProductEvents, _) = fetchFromSourceOfTruth(
            productTokens = missingProductTokens,
            productOptionTokens = setOf(),
            throwOnFailure = throwOnFailure,
        )

        // This order is important, as productOptions depend on products
        consumeEvents(fetchedProductEvents, productEventConsumer)
        onProductTokensReplicated(fetchedProductEvents.mapToSet { it.token })
    }

    private fun findProductsAndProductOptionsMissingLocally(productOptionTokens: Set<Token<PRODUCT_OPTION>>):
        Pair<Set<Token<PRODUCT>>, Set<Token<PRODUCT_OPTION>>> {
        val productAndProductOptions = getLocalProductAndProductOptions(productOptionTokens)

        val missingProductOptions = productOptionTokens - productAndProductOptions.mapToSet { it.productOptionToken }
        val requiredProductTokens = productAndProductOptions.mapToSet { it.productToken }
        val missingProducts = requiredProductTokens - filterLocalProducts(requiredProductTokens)

        return Pair(missingProducts, missingProductOptions)
    }

    private fun fetchFromSourceOfTruth(
        productTokens: Set<Token<PRODUCT>>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        throwOnFailure: Boolean,
    ): Pair<Set<ProductEvent>, Set<ProductOptionEvent>> {
        if (productTokens.isEmpty() && productOptionTokens.isEmpty()) {
            return Pair(setOf<ProductEvent>(), setOf<ProductOptionEvent>())
        }

        val (fetchedProductEvents, fetchedProductOptionEvents) = fetchEntityEvents(
            fetchRequest = FetchEntitiesRequest(
                entitiesData = getEntitiesData(productTokens, productOptionTokens),
            ),
            throwOnFailure = throwOnFailure,
        )

        // For ProductOptions that were not replicated, we might need to fetch the products entities linked to them
        // TODO(erickd) FD-261267 Improve BE API so given the product_option token, we can fetch all the
        // products as well
        val productsFromRecoveredOptions = fetchedProductOptionEvents.map { it.productToken }

        val (fetchedProductEventsOfFetchedProductOptions, _) = fetchFromSourceOfTruth(
            productTokens = productsFromRecoveredOptions.toSet(),
            productOptionTokens = setOf(),
            throwOnFailure = throwOnFailure,
        )

        return Pair(fetchedProductEvents + fetchedProductEventsOfFetchedProductOptions, fetchedProductOptionEvents)
    }

    private fun fetchEntityEvents(
        fetchRequest: FetchEntitiesRequest,
        throwOnFailure: Boolean,
    ): Pair<Set<ProductEvent>, Set<ProductOptionEvent>> {
        val response = fetchFromCatalogs(fetchRequest, throwOnFailure)
        return Pair(
            parseForClass(
                clazz = ProductEvent::class,
                entities = response.entities,
            ),
            parseForClass(
                clazz = ProductOptionEvent::class,
                entities = response.entities,
            ),
        )
    }

    private fun getEntitiesData(
        productTokens: Set<Token<PRODUCT>>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): List<FetchEntitiesData> {
        return productTokens.map { productToken ->
            FetchEntitiesData(
                token = productToken.id,
                fetchRelatedEntitiesType = listOf(TokenProto.Type.PRODUCT),
            )
        } + productOptionTokens.map { productOptionToken ->
            FetchEntitiesData(
                token = productOptionToken.id,
                fetchRelatedEntitiesType = listOf(TokenProto.Type.PRODUCT_OPTION),
            )
        }
    }

    private fun fetchFromCatalogs(
        fetchRequest: FetchEntitiesRequest,
        throwOnFailure: Boolean,
    ): FetchEntitiesResponse {
        val catalogsResponse =
            catalogsRPCClient.InternalFetchEntityEventPayload().safeExecuteGrpc(fetchRequest) { _, e ->
                logger.warn(e, "Error fetching entities from catalogs")

                if (throwOnFailure) {
                    throw e
                }

                FetchEntitiesResponse()
            }

        if (throwOnFailure && (fetchRequest.entitiesData.isNotEmpty() && catalogsResponse.entities.isEmpty())) {
            error("Fetching missing entities from catalogs failed")
        }

        return catalogsResponse
    }

    // need override
    private fun <T : Event, V : BatchEventConsumer<T>> consumeEvents(
        events: Collection<T>,
        consumer: V,
    ) {
        if (events.isNotEmpty()) {
            consumer.consumeBatch(events.toList())
        }
    }

    private fun <T : Event> parseForClass(
        clazz: KClass<T>,
        entities: List<EntitiesResponse>,
    ): Set<T> {
        return entities.asSequence()
            .filter { eventStreamName(clazz.java).streamName == it.entityStreamName }
            .mapToSet { gson.fromJson(it.entityJson, clazz.java) }
    }

    @YawnProjection
    data class ProductAndProductOptionJoined(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productToken: Token<PRODUCT>,
    )
}
