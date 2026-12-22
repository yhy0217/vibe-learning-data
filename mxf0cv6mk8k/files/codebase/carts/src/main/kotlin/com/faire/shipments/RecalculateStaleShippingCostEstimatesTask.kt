package com.faire.shipments

import com.faire.carts.persistence.DbCartShippingCostEstimateTable
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.EventPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.tasks.Task
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val CUTOFF_WEEKS = 2

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class RecalculateStaleShippingCostEstimatesTask @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val eventPublisher: EventPublisher,
) : Task {
    override fun doWork() {
        val cutoffDate = clock.currentDateTime().minusWeeks(CUTOFF_WEEKS)
        val staleEstimates = transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartShippingCostEstimateTable) { shippingEstimate ->
                addLe(shippingEstimate.lastEstimatedAt, cutoffDate)
                project(
                    RecalculateStaleShippingCostEstimatesTask_EstimateIdentifierProjection.create(
                        cartToken = shippingEstimate.cartToken,
                        brandToken = shippingEstimate.brandToken,
                        shippingWindowStart = shippingEstimate.shippingWindowStart,
                        shippingWindowDuration = shippingEstimate.shippingWindowDuration,
                    ),
                )
            }.list()
        }

        // we want to publish events instead of jobs because we collect the cart items in
        // the event handler
        val events = staleEstimates
            .asSequence()
            .map { it.cartToken to it.brandToken }
            .distinct()
            .map { (cartToken, brandToken) ->
                CalculateCartShippingEstimateEvent(
                    cartToken = cartToken,
                    brandToken = brandToken,
                )
            }
            .toList()

        events.chunked(100) { eventChunk ->
            eventPublisher.publishBatch(eventChunk, publishedAt = clock.currentDateTime())
        }
    }

    @YawnProjection
    data class EstimateIdentifier(
        val cartToken: Token<TokenType.CART>,
        val brandToken: Token<TokenType.BRAND>,
        val shippingWindowStart: DateTime?,
        val shippingWindowDuration: Int?,
    )
}
