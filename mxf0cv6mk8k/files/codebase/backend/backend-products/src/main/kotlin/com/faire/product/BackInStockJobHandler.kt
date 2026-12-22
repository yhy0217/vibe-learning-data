// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_USER_NOTIFICATION
import com.faire.common.TokenType.USER
import com.faire.common.isValidTokenOf
import com.faire.common.mapToSet
import com.faire.common.nullIfEmpty
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.localization.DynamoLocalizedFieldFetcher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.events.DbEventSubscription
import com.faire.events.EventSubscriptionQueries
import com.faire.images.ProductImageViews
import com.faire.images.productImageCandidatesWithOptionFallback
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.EventSubscriptionType
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.retailers.RetailerQueries
import com.faire.retailers.insights.RetailerBrandInsightBackInStockJob
import com.faire.retailers.notifications.RetailerUserNotificationManager
import com.faire.retailers.notifications.RetailerUserNotificationSetting.ENABLE_BACK_IN_STOCK_RICH_HUB_PERSISTENCE_261105
import com.faire.retailers.notifications.RetailerUserNotificationType.BACK_IN_STOCK_PUSH_PERSISTED
import com.faire.retailers.notifications.data.BackInStockPushPersistedNotificationData
import com.faire.settings.Settings
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

// Sets how long a back-in-stock hub notification stays visible if it's never dismissed by a
// subsequent out-of-stock transition (see DismissBackInStockNotificationListener): after this
// many days the restock signal is considered stale and the notification expires on its own.
private const val NOTIFICATION_EXPIRY_DAYS = 7

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class BackInStockJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val backInStockBrazeEventSender: BackInStockBrazeEventSender,
    private val ensureProductReplicationFromCatalogsService: EnsureProductReplicationFromCatalogsService,
    private val retailerUserNotificationManager: RetailerUserNotificationManager,
    private val dynamoLocalizedFieldFetcher: DynamoLocalizedFieldFetcher,
    private val settings: Settings,
    private val gson: Gson,
) : JobHandler<BackInStockJob> {
    override fun handle(job: BackInStockJob): JobRun {
        if (job.productOptionToken != null) {
            ensureProductReplicationFromCatalogsService.checkAndForceProductOptionsReplication(setOf(job.productOptionToken))
        } else {
            ensureProductReplicationFromCatalogsService.checkAndForceProductsReplication(setOf(job.productToken))
        }
        return transactor.callPrimary { session ->
            val (isForSale, brandToken) = if (job.productOptionToken != null) {
                val productAndProductOptionState = ProductQueries.getProductAndProductOptionState(
                    session = session,
                    productToken = job.productToken,
                    productOptionToken = job.productOptionToken,
                ) ?: return@callPrimary retryJob(job)
                Pair(productAndProductOptionState.isProductAndProductOptionForSale(), productAndProductOptionState.brandToken)
            } else {
                val productState = ProductQueries.getProductState(
                    session = session,
                    productToken = job.productToken,
                ) ?: return@callPrimary retryJob(job)
                Pair(productState.isForSale(), productState.brandToken)
            }

            if (!isForSale) {
                return@callPrimary JobRun.skip("Unnecessary job enqueued for ${job.productToken}, ${job.productOptionToken}")
            }

            val subscriptions = EventSubscriptionQueries.getIncompletedSubscriptionsByEventIdentifier(
                session = session,
                eventType = job.type,
                eventIdentifier = job.productOptionToken?.id ?: job.productToken.id,
            )

            // retrieving the associated retailer tokens for the user level subscriptions
            val userTokenToRetailerTokenMap = RetailerQueries.getRetailerTokensByUserTokens(
                session = session,
                userTokens = subscriptions.asSequence()
                    .filter { it.isUserLevelSubscription() }
                    .mapToSet { it.recipientIdentifier.toToken() },
            )

            val dbProduct = ProductQueries.findByToken(session, job.productToken)
            val productNameByLocale: MutableMap<LocaleKey, String> = mutableMapOf()
            val subscriptionIdToCompletionTime: MutableMap<Id<DbEventSubscription>, DateTime> = mutableMapOf()
            for (subscription in subscriptions) {
                // the back in stock subscription might be user level or retailer level while we in the midst of migrating
                val isUserLevelSubscription = subscription.isUserLevelSubscription()
                val recipientIdentifier = subscription.recipientIdentifier

                val retailerToken = if (isUserLevelSubscription) {
                    userTokenToRetailerTokenMap[recipientIdentifier.toToken()] ?: continue
                } else {
                    recipientIdentifier.toToken()
                }

                val notificationToken = if (isUserLevelSubscription) {
                    maybeCreatePersistedHubNotification(
                        session = session,
                        retailerToken = retailerToken,
                        userToken = recipientIdentifier.toToken(),
                        dbProduct = dbProduct,
                        productNameByLocale = productNameByLocale,
                        productOptionToken = job.productOptionToken,
                    )
                } else {
                    null
                }

                backInStockBrazeEventSender.compileAndSendForRetailer(
                    retailerToken = retailerToken,
                    subUserToken = recipientIdentifier.toToken<USER>().takeIf { isUserLevelSubscription },
                    eventParameters = BackInStockBrazeEventParameters(
                        productToken = job.productToken,
                        productOptionToken = job.productOptionToken,
                        retailerToken = retailerToken,
                        notificationToken = notificationToken,
                    ),
                )

                val currentDateTime = clock.currentDateTime()
                subscription.completedAt = currentDateTime
                subscriptionIdToCompletionTime[subscription.id] = currentDateTime

                jobPublisher.publish(
                    RetailerBrandInsightBackInStockJob(
                        brandToken = brandToken,
                        retailerToken = retailerToken,
                        productToken = job.productToken,
                        productOptionToken = job.productOptionToken,
                        productBackInStockAt = currentDateTime,
                    ),
                )
            }

            if (job.productOptionToken != null) {
                deleteDuplicateProductSubscriptions(
                    session = session,
                    recipientIdentifiers = subscriptions.map { it.recipientIdentifier },
                    productToken = job.productToken,
                    eventType = job.type,
                    subscriptionIdToCompletionTime = subscriptionIdToCompletionTime,
                )
            }

            return@callPrimary JobRun.done()
        }
    }

    private fun deleteDuplicateProductSubscriptions(
        session: ReadSession,
        recipientIdentifiers: List<String>,
        productToken: Token<PRODUCT>,
        eventType: EventSubscriptionType,
        subscriptionIdToCompletionTime: Map<Id<DbEventSubscription>, DateTime>,
    ) {
        val duplicateProductSubscriptions = EventSubscriptionQueries.incompleteSubscriptionsWithoutRecipientAction(
            session = session,
            eventType = eventType,
            recipientIdentifiers = recipientIdentifiers,
            eventIdentifiers = listOf(productToken.id),
        )
        val currentDateTime = clock.currentDateTime()
        for (duplicateSubscription in duplicateProductSubscriptions) {
            duplicateSubscription.completedAt = subscriptionIdToCompletionTime[duplicateSubscription.id]
                ?: currentDateTime
        }
    }

    private fun retryJob(job: BackInStockJob): JobRun {
        return JobRun.retry("Product or option is not present: ${job.productToken}, ${job.productOptionToken}")
    }

    private fun maybeCreatePersistedHubNotification(
        session: WriteSession,
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
        dbProduct: DbBackendProduct,
        productNameByLocale: MutableMap<LocaleKey, String>,
        productOptionToken: Token<PRODUCT_OPTION>?,
    ): Token<RETAILER_USER_NOTIFICATION>? {
        if (!settings.getAndRecordAssignment(retailerToken, ENABLE_BACK_IN_STOCK_RICH_HUB_PERSISTENCE_261105)) {
            return null
        }

        val dbRetailer = RetailerQueries.findByToken(session, retailerToken)
        val retailerLocaleKey = dbRetailer.getOriginalLocaleKey() ?: LocaleKey.ENGLISH
        val productName = productNameByLocale.getOrPut(retailerLocaleKey) {
            dynamoLocalizedFieldFetcher.fetchLocalizedFieldFromDynamo(
                entity = dbProduct,
                sourceProperty = DbBackendProduct::name,
                localeKey = retailerLocaleKey,
            )?.nullIfEmpty() ?: dbProduct.getNameForLocale(retailerLocaleKey)
        }

        return retailerUserNotificationManager.createOrGetActiveNotification(
            session = session,
            retailerToken = retailerToken,
            userToken = userToken,
            notificationType = BACK_IN_STOCK_PUSH_PERSISTED,
            parentToken = dbProduct.token.id,
            serializedData = gson.toJson(
                BackInStockPushPersistedNotificationData(
                    productToken = dbProduct.token,
                    productName = productName,
                    productOptionToken = productOptionToken,
                    presetExpiresAt = clock.currentDateTime().plusDays(NOTIFICATION_EXPIRY_DAYS),
                    productImageUrl = dbProduct.getRestockedImageUrl(productOptionToken),
                ),
            ),
            suppressPushEvent = true,
        )
    }
}

private fun DbBackendProduct.getRestockedImageUrl(productOptionToken: Token<PRODUCT_OPTION>?): String? {
    val restockedOption = productOptionToken?.let { token -> getNonDeletedOptions().firstOrNull { it.token == token } }
    val imageUrl = if (productOptionToken == null) {
        getProductPrimaryImageUrl()
    } else {
        restockedOption?.getBestImageToDisplay()?.url
    }
    return imageUrl?.nullIfEmpty()
}

private fun DbBackendProduct.getProductPrimaryImageUrl(): String? {
    return ProductImages.selectImage(
        candidates = productImageCandidatesWithOptionFallback(
            directProductImages = images,
            optionImages = getNonDeletedOptions().flatMap { it.images },
        ),
        selection = ProductImages.Selection.PRODUCT_PRIMARY,
        imageView = ProductImageViews.dbImageEntity,
    )?.url
}

private fun DbEventSubscription.isUserLevelSubscription(): Boolean {
    return recipientIdentifier.isValidTokenOf(USER)
}

private fun ProductQueries.ProductState.isForSale(): Boolean {
    return lifecycleState == PUBLISHED && state == FOR_SALE
}

private fun ProductQueries.ProductAndProductOptionState.isProductAndProductOptionForSale(): Boolean {
    return productOptionLifecycleState == PUBLISHED && productOptionState == FOR_SALE &&
        productLifecycleState == PUBLISHED && productState == FOR_SALE
}
