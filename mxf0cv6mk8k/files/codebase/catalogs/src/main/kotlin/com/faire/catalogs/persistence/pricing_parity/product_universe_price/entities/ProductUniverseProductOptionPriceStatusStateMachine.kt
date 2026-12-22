package com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.state_machine.StateMachine

/**
 * Valid status transitions for [DbCatalogProductUniverseProductOptionPrice], applied via
 * [DbCatalogProductUniverseProductOptionPrice.transitionStatus].
 *
 * - Human review (FR-014) resolves [ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED] to
 *   [ProductUniverseProductOptionPriceStatus.PENDING] or [ProductUniverseProductOptionPriceStatus.INVALID].
 * - Brand reject (V2) moves [ProductUniverseProductOptionPriceStatus.PENDING] →
 *   [ProductUniverseProductOptionPriceStatus.REJECTED] or [ProductUniverseProductOptionPriceStatus.APPEALED].
 * - An approved appeal decision (brand's price-issue rejection upheld) moves
 *   [ProductUniverseProductOptionPriceStatus.APPEALED] rows to
 *   [ProductUniverseProductOptionPriceStatus.REJECTED]. Note: [ProductUniverseProductOptionPriceStatus.REJECTED] here
 *   is not "the appeal was rejected" — it is the terminal status a mispricing issue reaches when the brand's
 *   rejection of the flag succeeds.
 * - A rejected appeal decision bounces [ProductUniverseProductOptionPriceStatus.APPEALED] rows back to
 *   [ProductUniverseProductOptionPriceStatus.PENDING] for re-evaluation.
 * - Brand retail price conforming to the reference MSRP auto-resolves rows in
 *   [ProductUniverseProductOptionPriceStatus.PENDING], [ProductUniverseProductOptionPriceStatus.REJECTED], or
 *   [ProductUniverseProductOptionPriceStatus.APPEALED] to
 *   [ProductUniverseProductOptionPriceStatus.RESOLVED].
 * - Aging out moves [ProductUniverseProductOptionPriceStatus.PENDING] →
 *   [ProductUniverseProductOptionPriceStatus.STALE], which late remediation can still auto-resolve.
 * - A brand's retail price moving back out of conformance inside the enforcement window re-opens
 *   [ProductUniverseProductOptionPriceStatus.RESOLVED] → [ProductUniverseProductOptionPriceStatus.PENDING].
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object ProductUniverseProductOptionPriceStatusStateMachine :
    StateMachine<ProductUniverseProductOptionPriceStatus, DbCatalogProductUniverseProductOptionPrice> by machine

private val machine =
    StateMachine.create<ProductUniverseProductOptionPriceStatus, DbCatalogProductUniverseProductOptionPrice>(
        taggedHostClass = ProductUniverseProductOptionPriceStatusStateMachine::class.java,
    ) {
        currentState { it.status }

        state(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED) {
            addTransition(ProductUniverseProductOptionPriceStatus.PENDING)
            addTransition(ProductUniverseProductOptionPriceStatus.INVALID)
        }

        state(ProductUniverseProductOptionPriceStatus.PENDING) {
            addTransition(ProductUniverseProductOptionPriceStatus.REJECTED)
            addTransition(ProductUniverseProductOptionPriceStatus.APPEALED)
            addTransition(ProductUniverseProductOptionPriceStatus.RESOLVED)
            addTransition(ProductUniverseProductOptionPriceStatus.STALE)
        }

        state(ProductUniverseProductOptionPriceStatus.REJECTED) {
            addTransition(ProductUniverseProductOptionPriceStatus.RESOLVED)
        }

        state(ProductUniverseProductOptionPriceStatus.APPEALED) {
            addTransition(ProductUniverseProductOptionPriceStatus.PENDING)
            addTransition(ProductUniverseProductOptionPriceStatus.REJECTED)
            addTransition(ProductUniverseProductOptionPriceStatus.RESOLVED)
        }

        state(ProductUniverseProductOptionPriceStatus.STALE) {
            addTransition(ProductUniverseProductOptionPriceStatus.RESOLVED)
        }

        state(ProductUniverseProductOptionPriceStatus.RESOLVED) {
            addTransition(ProductUniverseProductOptionPriceStatus.PENDING)
        }

        state(ProductUniverseProductOptionPriceStatus.INVALID)
    }
