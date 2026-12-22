package com.faire.carts.duties

import com.faire.carts.ProductUpdateRefreshCartTaxDetailsEvent
import com.faire.carts.persistence.DbCartItemTable
import com.faire.common.mapToSet
import com.faire.core.event.EventPublisher
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.DISABLE_PRODUCT_UPDATE_REFRESH_CART_TAX_DETAILS_EVENT
import com.faire.shipments.CoreShipmentSetting.REFRESH_PRODUCT_CARTS_TAX_DETAILS_PAGE_SIZE
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.query.YawnQueryOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class RefreshProductCartsTaxDetailsJobHandler @Inject constructor(
    private val eventPublisher: EventPublisher,
    private val clock: Clock,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : JobHandler<RefreshProductCartsTaxDetailsJob> {
    override fun handle(job: RefreshProductCartsTaxDetailsJob): JobRun {
        if (settings.get(DISABLE_PRODUCT_UPDATE_REFRESH_CART_TAX_DETAILS_EVENT)) {
            // TODO: cleanup Job + Event with setting cleanup
            logger.info(
                "RefreshProductCartsTaxDetailsJobHandler skipping event publishing for ${job.productToken} " +
                    "because of DISABLE_PRODUCT_UPDATE_REFRESH_CART_TAX_DETAILS_EVENT.",
            )
            return JobRun.done()
        }

        val productToken = job.productToken
        val pageSize = settings.get(REFRESH_PRODUCT_CARTS_TAX_DETAILS_PAGE_SIZE)

        val cartItems = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbCartItemTable) { cartItemTable ->
                addEq(cartItemTable.productToken, productToken)
                addEq(cartItemTable.hasPositiveQuantity, true)
                addIsNull(cartItemTable.checkedOutAt)
            }.paginate(
                page = PageNumber.zeroIndexed(job.pageNumber) / pageSize,
                orders = listOf(
                    { YawnQueryOrder.asc(id) },
                ),
            ).list()
        }

        if (cartItems.isEmpty()) {
            return JobRun.done()
        }

        val cartItemsByCart = cartItems.groupBy { it.cartToken }

        val allRefreshCartTaxDetailsEvents = mutableListOf<ProductUpdateRefreshCartTaxDetailsEvent>()

        for ((cartToken, groupedCartItems) in cartItemsByCart) {
            val cartItemsByBrand = groupedCartItems.groupBy { it.brandToken }

            val refreshCartTaxDetailsEvents = cartItemsByBrand.map { (brandToken, brandCartItems) ->
                ProductUpdateRefreshCartTaxDetailsEvent(
                    cartToken = cartToken,
                    brandToken = brandToken,
                    modifiedCartItemTokens = brandCartItems.mapToSet { it.token },
                )
            }

            allRefreshCartTaxDetailsEvents.addAll(refreshCartTaxDetailsEvents)
        }

        eventPublisher.publishBatchAsync(
            events = allRefreshCartTaxDetailsEvents,
            publishedAt = clock.currentDateTime(),
        )

        val processedCarts = cartItemsByCart.keys.size
        val processedCartItems = cartItems.size

        logger.info(
            "RefreshProductCartsTaxDetailsJobHandler queued RefreshCartTaxDetailsEvent for active carts " +
                "with $productToken, processed $processedCartItems cart items across $processedCarts carts.",
        )

        jobPublisher.publish(
            RefreshProductCartsTaxDetailsJob(
                productToken = productToken,
                pageNumber = job.pageNumber + 1,
            ),
        )

        return JobRun.done()
    }
}
