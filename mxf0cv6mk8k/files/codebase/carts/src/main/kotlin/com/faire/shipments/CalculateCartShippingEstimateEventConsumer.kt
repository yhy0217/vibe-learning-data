package com.faire.shipments

import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CartShippingCostEstimateQueries
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHUNK_SIZE = 100

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class CalculateCartShippingEstimateEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
) : BatchEventConsumer<CalculateCartShippingEstimateEvent> {
    override fun consumeBatch(events: List<CalculateCartShippingEstimateEvent>) {
        val cartToBrandTokens = events.groupBy { it.cartToken }
            .mapValues { (_, values) -> values.mapToSet { it.brandToken } }

        val jobs = transactor.callPrimaryReadOnly { session ->
            cartToBrandTokens.flatMap { (cartToken, brandTokens) ->
                val cartEstimateInfo = CartQueries.findAllItemsWithPositiveQuantityForBrandsLight(
                    session,
                    cartToken,
                    brandTokens,
                )
                cartEstimateInfo.groupBy { EventGroup(it.cartToken, it.brandToken) }
                    .map { (key, value) ->
                        CalculateCartShippingCostEstimationJob(
                            cartToken = key.cartToken,
                            brandToken = key.brandToken,
                            brandCartItemTokens = value.mapToSet { info -> info.token },
                        )
                    }
            }
        }

        jobs.chunked(CHUNK_SIZE) { chunk ->
            jobPublisher.publishInBatch(chunk)
        }

        // Any events which did not produce jobs correspond to cart queries that yielded no items.
        //  No job means corresponding rows would therefore never be updated or cleaned up. Hence we delete them here
        val allEvents = events.mapToSet { EventGroup(it.cartToken, it.brandToken) }
        val eventsWithUpdate = jobs.mapToSet { EventGroup(it.cartToken, it.brandToken) }
        val eventsWithoutCorrespondingUpdate = allEvents - eventsWithUpdate
        transactor.callPrimary { session ->
            for (event in eventsWithoutCorrespondingUpdate) {
                val estimates = CartShippingCostEstimateQueries.getEstimatesForBrandInCart(
                    session,
                    event.cartToken,
                    event.brandToken,
                )
                for (estimate in estimates) {
                    session.delete(estimate)
                }
            }
        }
    }

    internal data class EventGroup(
        val cartToken: Token<TokenType.CART>,
        val brandToken: Token<TokenType.BRAND>,
    )
}
