package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.shop_integration.PreorderSignalSource
import com.faire.shop_integration.PreorderSyncSettings
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSyncSettingsPersistor
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductFixtures
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.listener.PosSyncEventJob
import com.faire.shop_integration.syncpos.listener.PosSyncEventType
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.entities.SellingPlan
import com.faire.test.shop_integration.clients.shopify.entities.SellingPlanGroup
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

@Singleton
internal class ShopifySellingPlanGroupSyncTestHelper @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val posProductFixtures: PosProductFixtures,
    private val sellingPlanGroupsGraphQLClient: FakeSellingPlanGroupsGraphQLClient,
    private val testerBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>,
    private val persistor: ShopifySellingPlanGroupPersistor,
    private val preorderSyncSettingsPersistor: PreorderSyncSettingsPersistor,
    private val sellingPlanGroupFactory: DbShopifySellingPlanGroup.Factory,
) {
    data class OnboardedPosLink(
        val posLinkToken: Token<RETAILER_POS_LINK>,
        val posLinkId: Id<DbPosLink>,
    )

    fun onboardSalesChannelBrand(): OnboardedPosLink {
        val posLinkToken = testerBuilder.get().completeIntegrationOnboarding().buildBrandTester().posLinkToken!!
        val posLinkId = transactor.callPrimaryReadOnly { PosLinkQueries.findByToken(it, posLinkToken).id }
        return OnboardedPosLink(posLinkToken = posLinkToken, posLinkId = posLinkId)
    }

    fun moveBrandLinkToLinking(posLinkId: Id<DbPosLink>) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkId)!!
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)
            val dbPosLink = session.load(posLinkId)
            dbPosLink.moveFromLinkedToLinkingState()
            session.update(dbPosLink)
            dbBrandLink.moveToLinkingState()
            session.update(dbBrandLink)
            dbPosLink.advanceFromLinkingToLinkedState(clock.currentInstant())
            session.update(dbPosLink)
        }
    }

    fun savePreorderSignalSources(posLinkId: Id<DbPosLink>, vararg sources: PreorderSignalSource.Source) {
        transactor.callPrimary { session ->
            preorderSyncSettingsPersistor.save(
                session = session,
                dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkId)!!,
                newPreorderSyncSettings = PreorderSyncSettings(
                    preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
                    preorderSignalSources = sources.map { source -> PreorderSignalSource(source = source) },
                ),
            )
        }
    }

    fun createProduct(
        posLinkId: Id<DbPosLink>,
        externalId: String,
        optionExternalIds: Set<String>,
    ): Map<String, Id<DbPosProductOption>> {
        return transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            posProductFixtures.createProductWithOptions(
                session = session,
                dbPosLink = dbPosLink,
                externalId = externalId,
                optionExternalIds = optionExternalIds,
            )
        }
    }

    fun addSellingPlanGroupOnShopify(productIds: Set<Long> = setOf(), optionIds: Set<Long> = setOf()): SellingPlanGroup {
        return sellingPlanGroupsGraphQLClient.addSellingPlanGroup(
            merchantId = PosTestDefaults.MERCHANT_ID,
            name = "Preorder",
            plans = listOf(SellingPlan(1, "Plan", "PRE_ORDER", "ASAP", null)),
            productIds = productIds,
            optionIds = optionIds,
        )
    }

    fun storeSellingPlanGroups(posLinkId: Id<DbPosLink>, externalIds: List<String>, deleted: Boolean = false) {
        transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            for (externalId in externalIds) {
                val dbSellingPlanGroup = sellingPlanGroupFactory.create(
                    session = session,
                    dbPosLink = dbPosLink,
                    externalId = externalId,
                    name = externalId,
                    merchantCode = externalId,
                    appId = null,
                )
                dbSellingPlanGroup.deleted = deleted
            }
        }
    }

    data class LocalGroup(
        val name: String,
        val deleted: Boolean,
        val version: Long,
    )

    fun findGroup(posLinkId: Id<DbPosLink>, groupExternalId: String): LocalGroup? {
        return transactor.callPrimaryReadOnly { session ->
            ShopifySellingPlanGroupQueries.singleOrNullByExternalId(
                session = session,
                posLinkId = posLinkId,
                externalId = ExternalSellingPlanGroupId(groupExternalId),
            )?.let { dbSellingPlanGroup ->
                LocalGroup(
                    name = dbSellingPlanGroup.name,
                    deleted = dbSellingPlanGroup.deleted,
                    version = dbSellingPlanGroup.version,
                )
            }
        }
    }

    fun linkedOptionExternalIds(posLinkId: Id<DbPosLink>, groupExternalId: String): List<String> {
        return transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(
                session = session,
                posLinkId = posLinkId,
                externalId = ExternalSellingPlanGroupId(groupExternalId),
            ) ?: return@callPrimaryReadOnly listOf()
            ShopifySellingPlanGroupProductOptionQueries.findByGroupId(session, dbSellingPlanGroup.id)
                .map { dbLink -> dbLink.posProductOption.external_id }
        }
    }

    fun markSellingPlanGroupDeleted(posLinkId: Id<DbPosLink>, groupExternalId: String) {
        transactor.callPrimary { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalIdForUpdate(
                session = session,
                posLinkId = posLinkId,
                externalId = ExternalSellingPlanGroupId(groupExternalId),
            )!!
            persistor.markSellingPlanGroupDeleted(session, dbSellingPlanGroup)
        }
    }

    fun linkOptionLikeProductPull(posLinkId: Id<DbPosLink>, optionId: Id<DbPosProductOption>, groupExternalId: String) {
        transactor.callPrimary { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(
                session = session,
                posLinkId = posLinkId,
                externalId = ExternalSellingPlanGroupId(groupExternalId),
            )!!
            persistor.updateSellingPlanGroupsLinkedToProductOptions(
                session = session,
                sellingPlanGroupIdsByDbOption = mapOf(session.load(optionId) to setOf(dbSellingPlanGroup.id)),
                skipDeletedSellingPlanGroups = true,
            )
        }
    }

    fun createGroupLikeProductPull(posLinkId: Id<DbPosLink>, groupExternalId: String) {
        transactor.callPrimary { session ->
            persistor.saveSellingPlanGroups(
                session = session,
                dbPosLink = session.load(posLinkId),
                groups = listOf(
                    SellingPlanGroupData(
                        externalId = ExternalSellingPlanGroupId(groupExternalId),
                        appId = null,
                        name = "Preorder",
                        merchantCode = "Preorder",
                        plans = listOf(),
                    ),
                ),
                skipDeletedSellingPlanGroups = true,
            )
        }
    }

    data class RefetchRequest(
        val id: Id<DbShopifySellingPlanRefetchRequest>,
        val status: ShopifySellingPlanRefetchRequestStatus,
        val attemptCount: Int,
        val lastAttemptAt: Instant,
        val lastFailure: String?,
    )

    fun optionId(posLinkId: Id<DbPosLink>, optionExternalId: String): Id<DbPosProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            PosProductOptionQueries.findIdsByExternalIds(session, posLinkId, listOf(optionExternalId)).single()
        }
    }

    fun findSellingPlanRefetchRequestsForOption(posLinkId: Id<DbPosLink>, optionExternalId: String): List<RefetchRequest> {
        val optionId = optionId(posLinkId, optionExternalId)
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbShopifySellingPlanRefetchRequestTable) { requests ->
                addEq(requests.posProductOption.foreignKey, optionId)
                orderAsc(requests.id)
            }.list().map { dbRequest ->
                RefetchRequest(
                    id = dbRequest.id,
                    status = dbRequest.status,
                    attemptCount = dbRequest.attemptCount,
                    lastAttemptAt = dbRequest.lastAttemptAt,
                    lastFailure = dbRequest.lastFailure,
                )
            }
        }
    }

    fun findSellingPlansUpdatedProductExternalIds(jobs: List<PosSyncEventJob>): List<String> {
        return transactor.callPrimaryReadOnly { session ->
            jobs.asSequence()
                .filter { job -> job.posSyncEvent.eventType == PosSyncEventType.SELLING_PLANS_UPDATED }
                .flatMap { job -> job.posSyncEvent.posProductIds }
                .map { productId -> session.load(productId).external_id }
                .toList()
        }
    }
}
