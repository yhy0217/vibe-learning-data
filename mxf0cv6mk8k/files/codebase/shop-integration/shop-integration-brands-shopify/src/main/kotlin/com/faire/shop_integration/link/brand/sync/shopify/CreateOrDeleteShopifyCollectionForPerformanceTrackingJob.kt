package com.faire.shop_integration.link.brand.sync.shopify

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobHandler.AbortJobException
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.sync.shopify.ShopifyPerformanceTrackingCollectionCreateFailedMetric.Labels
import com.faire.shop_integration.link.brand.sync.shopify.ShopifyPerformanceTrackingCollectionCreateFailedMetric.NextStep
import com.faire.shop_integration.link.brand.sync.shopify.ShopifyPerformanceTrackingCollectionCreateFailedMetric.Reason
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLCollectionClient
import com.faire.shop_integration.syncpos.shopify.client.ShopifySearchQuery
import com.faire.shop_integration.syncpos.shopify.collection.DbShopifyCollection
import com.faire.shop_integration.syncpos.shopify.collection.DbShopifyCollection.Companion.CollectionType
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionProductRankQueries
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import com.graphql.client.shopify.generated.DateTime
import com.graphql.client.shopify.generated.enums.CollectionRuleColumn
import com.graphql.client.shopify.generated.enums.CollectionRuleRelation
import com.graphql.client.shopify.generated.enums.CollectionSortOrder
import com.graphql.client.shopify.generated.inputs.CollectionInput
import com.graphql.client.shopify.generated.inputs.CollectionRuleInput
import com.graphql.client.shopify.generated.inputs.CollectionRuleSetInput
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import com.graphql.client.shopify.generated.createcollection.CollectionCreatePayload as CreateCollectionGraphQLCollectionCreatePayload

private const val SHOPIFY_COLLECTION_FOR_PERFORMANCE_TRACKING_HANDLE = "for-shopify-performance-tracking"

private val logger = Logger.getLogger(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)

internal data class CreateOrDeleteShopifyCollectionForPerformanceTrackingJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

@TagProductArea(ProductArea.BRAND_SHOPIFY_PERFORMANCE_TRACKING)
@Singleton
internal class CreateOrDeleteShopifyCollectionForPerformanceTrackingJobHandler @Inject internal constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val jobLocker: JobLocker,
    private val shopifyCollectionFactory: DbShopifyCollection.Factory,
    private val shopifyGraphQLCollectionClient: ShopifyGraphQLCollectionClient,
    private val stringTranslator: StringTranslator,
    private val transactor: Transactor,
) :
    TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, CreateOrDeleteShopifyCollectionForPerformanceTrackingJob>() {
    override fun handleInTokenScope(job: CreateOrDeleteShopifyCollectionForPerformanceTrackingJob): JobRun {
        return jobLocker.getLockAndDoWork(
            lockName = "${javaClass.name}:${job.identifierToken}",
            handleNotAcquired = { reason ->
                JobRun.skip("Could not acquire lock: $reason")
            },
            lockDuration = 30.seconds,
        ) {
            handleAfterAcquiringLock(job)
        }
    }

    private fun handleAfterAcquiringLock(job: CreateOrDeleteShopifyCollectionForPerformanceTrackingJob): JobRun {
        val actionRequired = transactor.callReplicaReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, job.identifierToken)

            val dbShopifyPerformanceTrackingSetting = dbBrandLink.shopifyPerformanceTrackingSetting
                ?: throw AbortJobException("DbShopifyPerformanceTrackingSetting is missing")

            if (dbShopifyPerformanceTrackingSetting.shareShopifyPerformanceDataWithFaire) {
                ActionRequired(
                    action = ActionRequired.Action.CREATE,
                    shopifyCollectionExternalId = dbShopifyPerformanceTrackingSetting.shopifyCollection?.external_id,
                )
            } else {
                if (dbShopifyPerformanceTrackingSetting.shopifyCollection == null) {
                    throw SkipJobException("Collection does not exist")
                }

                ActionRequired(
                    action = ActionRequired.Action.DELETE,
                    shopifyCollectionExternalId = dbShopifyPerformanceTrackingSetting.shopifyCollection?.external_id,
                )
            }
        }

        when (actionRequired.action) {
            ActionRequired.Action.CREATE -> createShopifyCollectionForPerformanceTracking(
                brandLinkToken = job.identifierToken,
                shopifyCollectionExternalId = actionRequired.shopifyCollectionExternalId,
            )
            ActionRequired.Action.DELETE -> deleteShopifyCollectionForPerformanceTracking(
                brandLinkToken = job.identifierToken,
                shopifyCollectionExternalId = actionRequired.shopifyCollectionExternalId,
            )
        }

        return JobRun.done()
    }

    private fun createShopifyCollectionForPerformanceTracking(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        shopifyCollectionExternalId: String?,
    ) {
        skipJobIfCollectionExistsInFaireAndShopify(shopifyCollectionExternalId)

        val collection = findCollectionInShopify()
            ?: createCollectionInShopify(
                brandLinkToken = brandLinkToken,
                deletedCollectionExternalId = shopifyCollectionExternalId,
            )

        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)

            val dbShopifyPerformanceTrackingSetting = dbBrandLink.shopifyPerformanceTrackingSetting!!
            val replacedShopifyCollection = dbShopifyPerformanceTrackingSetting.shopifyCollection

            val dbShopifyCollection = shopifyCollectionFactory.create(
                session = session,
                posLink = dbBrandLink.pos_link,
                externalId = collection.externalId,
                title = collection.title,
                externalUpdatedAt = Instant.parse(collection.updatedAt),
                sortOrder = collection.sortOrder,
                collectionType = CollectionType.SMART,
            )

            dbShopifyPerformanceTrackingSetting.shopifyCollection = dbShopifyCollection
            session.update(dbShopifyPerformanceTrackingSetting)

            if (replacedShopifyCollection != null) {
                softDeleteReplacedShopifyCollection(session = session, replacedShopifyCollection = replacedShopifyCollection)
            }
        }
    }

    private fun softDeleteReplacedShopifyCollection(session: WriteSession, replacedShopifyCollection: DbShopifyCollection) {
        ShopifyCollectionProductRankQueries.findByCollectionId(session, replacedShopifyCollection.id)
            .forEach { session.delete(it) }
        replacedShopifyCollection.deleted = true
        session.update(replacedShopifyCollection)
    }

    private fun skipJobIfCollectionExistsInFaireAndShopify(shopifyCollectionExternalId: String?) {
        if (shopifyCollectionExternalId != null) {
            if (getExistingCollectionIdFromShopify(shopifyCollectionExternalId) != null) {
                throw SkipJobException("Collection already exists")
            }
            logger.info("Collection has been deleted from Shopify, recreating")
        }
    }

    private fun findCollectionInShopify(): GetOrCreateShopifyCollectionResult? {
        val existingCollection = shopifyGraphQLCollectionClient.getCollectionByQuery(
            posCredentials = brandLinkScoping.posCredentials!!,
            query = ShopifySearchQuery.Builder()
                .addEq(ShopifySearchQuery.Field.Handle, SHOPIFY_COLLECTION_FOR_PERFORMANCE_TRACKING_HANDLE)
                .addEq(ShopifySearchQuery.Field.CollectionType, CollectionType.SMART.value)
                .build(),
        ) ?: return null

        return GetOrCreateShopifyCollectionResult(
            externalId = existingCollection.id,
            title = existingCollection.title,
            updatedAt = existingCollection.updatedAt,
            sortOrder = existingCollection.sortOrder,
        )
    }

    private fun createCollectionInShopify(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        deletedCollectionExternalId: String?,
    ): GetOrCreateShopifyCollectionResult {
        logger.info("Creating Shopify collection for performance tracking")

        val payloadWithFixedHandle = requestCollectionCreate(handle = SHOPIFY_COLLECTION_FOR_PERFORMANCE_TRACKING_HANDLE)
        val fixedHandleWasRejected = payloadWithFixedHandle.wasHandleRejected()
        val payload = if (fixedHandleWasRejected) {
            recordCreateFailure(reason = Reason.HANDLE_REJECTED, nextStep = NextStep.RETRY_WITH_GENERATED_HANDLE)
            logger.info("Performance tracking collection handle was rejected, creating it with a generated handle")
            requestCollectionCreate(handle = null)
        } else {
            payloadWithFixedHandle
        }

        val collection = payload?.collection
        if (collection == null) {
            recordCreateFailure(reason = payload.toCreateFailureReason(), nextStep = NextStep.ABORT)
            if (fixedHandleWasRejected) {
                clearDeletedCollectionReference(brandLinkToken, deletedCollectionExternalId)
            }
            throw AbortJobException(
                "Failed to create Shopify collection for performance tracking: " +
                    payload?.userErrors.orEmpty().joinToString { "${it.field}: ${it.message}" },
            )
        }

        return GetOrCreateShopifyCollectionResult(
            externalId = collection.id,
            title = collection.title,
            updatedAt = collection.updatedAt,
            sortOrder = collection.sortOrder,
        )
    }

    private fun requestCollectionCreate(handle: String?): CreateCollectionGraphQLCollectionCreatePayload? {
        return shopifyGraphQLCollectionClient.createCollection(
            posCredentials = brandLinkScoping.posCredentials!!,
            collectionInput = CollectionInput(
                title = stringTranslator.get("retailers_pos.shopify_performance_tracking.collection_title"),
                descriptionHtml = stringTranslator.get(
                    "retailers_pos.shopify_performance_tracking.collection_description",
                ),
                sortOrder = CollectionSortOrder.BEST_SELLING,
                ruleSet = CollectionRuleSetInput(
                    appliedDisjunctively = true,
                    rules = listOf(
                        CollectionRuleInput(
                            column = CollectionRuleColumn.VARIANT_PRICE,
                            condition = "0",
                            relation = CollectionRuleRelation.EQUALS,
                        ),
                        CollectionRuleInput(
                            column = CollectionRuleColumn.VARIANT_PRICE,
                            condition = "0",
                            relation = CollectionRuleRelation.NOT_EQUALS,
                        ),
                    ),
                ),
                handle = handle,
            ),
        )
    }

    private fun CreateCollectionGraphQLCollectionCreatePayload?.wasHandleRejected(): Boolean {
        return this?.userErrors.orEmpty().any { userError -> "handle" in userError.field.orEmpty() }
    }

    private fun CreateCollectionGraphQLCollectionCreatePayload?.toCreateFailureReason(): Reason {
        return when {
            wasHandleRejected() -> Reason.HANDLE_REJECTED
            this?.userErrors.orEmpty().isNotEmpty() -> Reason.OTHER_USER_ERROR
            else -> Reason.NO_COLLECTION_RETURNED
        }
    }

    private fun recordCreateFailure(reason: Reason, nextStep: NextStep) {
        ShopifyPerformanceTrackingCollectionCreateFailedMetric.increment(
            Labels.REASON withValue reason,
            Labels.NEXT_STEP withValue nextStep,
        )
    }

    private fun clearDeletedCollectionReference(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        deletedCollectionExternalId: String?,
    ) {
        if (deletedCollectionExternalId == null) {
            return
        }

        transactor.callPrimary { session ->
            val dbShopifyPerformanceTrackingSetting =
                BrandLinkQueries.findByToken(session, brandLinkToken).shopifyPerformanceTrackingSetting
                    ?: return@callPrimary

            if (dbShopifyPerformanceTrackingSetting.shopifyCollection?.external_id == deletedCollectionExternalId) {
                dbShopifyPerformanceTrackingSetting.shopifyCollection = null
                session.update(dbShopifyPerformanceTrackingSetting)
            }
        }
    }

    private fun deleteShopifyCollectionForPerformanceTracking(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        shopifyCollectionExternalId: String?,
    ) {
        if (shopifyCollectionExternalId == null) {
            throw SkipJobException("No reference to the Shopify collection")
        }

        val existingCollectionId = getExistingCollectionIdFromShopify(shopifyCollectionExternalId)

        if (existingCollectionId != null) {
            logger.info(
                message = "Deleting Shopify collection for performance tracking",
                metadata = mapOf(
                    "collectionId" to existingCollectionId,
                ),
            )
            shopifyGraphQLCollectionClient.deleteCollection(
                posCredentials = brandLinkScoping.posCredentials!!,
                collectionId = existingCollectionId,
            )
        }

        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)

            val dbShopifyPerformanceTrackingSetting = dbBrandLink.shopifyPerformanceTrackingSetting!!
            dbShopifyPerformanceTrackingSetting.shopifyCollection = null

            session.update(dbShopifyPerformanceTrackingSetting)
        }
    }

    private fun getExistingCollectionIdFromShopify(externalId: String): String? {
        return shopifyGraphQLCollectionClient.getCollectionId(
            posCredentials = brandLinkScoping.posCredentials!!,
            collectionId = externalId,
        )
    }

    private data class GetOrCreateShopifyCollectionResult(
        val externalId: String,
        val title: String,
        val updatedAt: DateTime,
        val sortOrder: CollectionSortOrder,
    )

    private data class ActionRequired(
        val action: Action,
        val shopifyCollectionExternalId: String?,
    ) {
        enum class Action {
            CREATE,
            DELETE,
        }
    }
}
