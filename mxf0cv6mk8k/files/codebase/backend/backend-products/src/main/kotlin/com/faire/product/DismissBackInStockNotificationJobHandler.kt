package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.fromJsonSafe
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.retailers.notifications.RetailerUserNotificationService
import com.faire.retailers.notifications.RetailerUserNotificationType.BACK_IN_STOCK_PUSH_PERSISTED
import com.faire.retailers.notifications.data.BackInStockPushPersistedNotificationData
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class DismissBackInStockNotificationJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val retailerUserNotificationService: RetailerUserNotificationService,
    private val gson: Gson,
) : JobHandler<DismissBackInStockNotificationJob> {
    override fun handle(job: DismissBackInStockNotificationJob): JobRun {
        return transactor.callPrimary { session ->
            val backInStock by lazy { isBackInStock(session, job) }

            retailerUserNotificationService.dismissNotificationsWithParentToken(
                session = session,
                parentToken = job.productToken.id,
                notificationType = BACK_IN_STOCK_PUSH_PERSISTED,
                shouldDismiss = { serializedData ->
                    // The product/option may have restocked again after this job was enqueued but before
                    // it was processed; in that case, the notification created by the restock is valid
                    // and should not be dismissed by this stale job.
                    !backInStock && matchesTriggeringOption(serializedData, job.productOptionToken)
                },
            )

            JobRun.done()
        }
    }

    private fun isBackInStock(session: ReadSession, job: DismissBackInStockNotificationJob): Boolean {
        return if (job.productOptionToken != null) {
            val state = ProductQueries.getProductAndProductOptionState(
                session = session,
                productToken = job.productToken,
                productOptionToken = job.productOptionToken,
            )
            state != null &&
                state.productLifecycleState == PUBLISHED && state.productState == FOR_SALE &&
                state.productOptionLifecycleState == PUBLISHED && state.productOptionState == FOR_SALE
        } else {
            val state = ProductQueries.getProductState(session = session, productToken = job.productToken)
            state != null && state.lifecycleState == PUBLISHED && state.state == FOR_SALE
        }
    }

    /**
     * A notification's [BackInStockPushPersistedNotificationData.productOptionToken] records which option
     * (if any) triggered it. Only dismiss a notification if this out-of-stock transition applies to it: a
     * product-level transition (null [triggeringOptionToken], meaning every option is now unsellable)
     * always applies, but an option-level transition should leave alone a notification recorded against a
     * different, still-for-sale option on the same product.
     */
    private fun matchesTriggeringOption(serializedData: String?, triggeringOptionToken: Token<PRODUCT_OPTION>?): Boolean {
        if (triggeringOptionToken == null) {
            return true
        }
        if (serializedData == null) {
            return false
        }
        val notificationData = gson.fromJsonSafe<BackInStockPushPersistedNotificationData>(serializedData)
        if (notificationData == null) {
            return false
        }
        return notificationData.productOptionToken == triggeringOptionToken
    }
}
