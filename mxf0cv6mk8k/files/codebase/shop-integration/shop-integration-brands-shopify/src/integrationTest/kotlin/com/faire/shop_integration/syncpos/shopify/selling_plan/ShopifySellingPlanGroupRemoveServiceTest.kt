package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.listener.PosSyncEventJob
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SELLING_PLAN_GROUP_EXTERNAL_ID = "1"
private const val OTHER_SELLING_PLAN_GROUP_EXTERNAL_ID = "2"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifySellingPlanGroupRemoveServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var removeService: ShopifySellingPlanGroupRemoveService

    @Inject
    private lateinit var persistor: ShopifySellingPlanGroupPersistor

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var helper: ShopifySellingPlanGroupSyncTestHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>
    private lateinit var optionIds: Map<String, Id<DbPosProductOption>>

    @BeforeEach
    fun setUp() {
        val onboarded = helper.onboardSalesChannelBrand()
        posLinkToken = onboarded.posLinkToken
        posLinkId = onboarded.posLinkId
        optionIds = listOf("100", "200", "300", "400", "500").zip(listOf("101", "102", "103", "104", "105"))
            .map { (productExternalId, optionExternalId) -> helper.createProduct(posLinkId, productExternalId, setOf(optionExternalId)) }
            .reduce { allOptionIds, productOptionIds -> allOptionIds + productOptionIds }
    }

    @Test
    fun `removing a selling plan group marks it and its selling plans deleted and removes its product option links over several batches and raises its version`() {
        createSellingPlanGroupOnFaire(SELLING_PLAN_GROUP_EXTERNAL_ID, optionIds.keys)
        createSellingPlanGroupOnFaire(OTHER_SELLING_PLAN_GROUP_EXTERNAL_ID, setOf("101"))
        val versionBeforeRemove = helper.findGroup(posLinkId, SELLING_PLAN_GROUP_EXTERNAL_ID)!!.version

        removeSellingPlanGroup(SELLING_PLAN_GROUP_EXTERNAL_ID)

        assertThat(helper.findGroup(posLinkId, SELLING_PLAN_GROUP_EXTERNAL_ID)!!.version).isGreaterThan(versionBeforeRemove)
        assertThat(helper.linkedOptionExternalIds(posLinkId, SELLING_PLAN_GROUP_EXTERNAL_ID)).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(SELLING_PLAN_GROUP_EXTERNAL_ID))!!
            assertThat(dbSellingPlanGroup.deleted).isTrue()
            assertThat(ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id).single().deleted).isTrue()
        }
        assertThat(helper.findGroup(posLinkId, OTHER_SELLING_PLAN_GROUP_EXTERNAL_ID)!!.deleted).isFalse()
        assertThat(helper.linkedOptionExternalIds(posLinkId, OTHER_SELLING_PLAN_GROUP_EXTERNAL_ID)).containsExactly("101")
    }

    @Test
    fun `removing a selling plan group notifies all its products`() {
        createSellingPlanGroupOnFaire(SELLING_PLAN_GROUP_EXTERNAL_ID, optionIds.keys)
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()

        removeSellingPlanGroup(SELLING_PLAN_GROUP_EXTERNAL_ID)

        assertThat(helper.findSellingPlansUpdatedProductExternalIds(jobPublisher.takePublishedJobs<PosSyncEventJob>()).toSet())
            .containsExactlyInAnyOrder("100", "200", "300", "400", "500")
    }

    @Test
    fun `removing a selling plan group already marked deleted with no product option links leaves it deleted with no product option links`() {
        createSellingPlanGroupOnFaire(SELLING_PLAN_GROUP_EXTERNAL_ID, setOf())
        helper.markSellingPlanGroupDeleted(posLinkId, SELLING_PLAN_GROUP_EXTERNAL_ID)

        removeSellingPlanGroup(SELLING_PLAN_GROUP_EXTERNAL_ID)

        assertThat(helper.findGroup(posLinkId, SELLING_PLAN_GROUP_EXTERNAL_ID)!!.deleted).isTrue()
        assertThat(helper.linkedOptionExternalIds(posLinkId, SELLING_PLAN_GROUP_EXTERNAL_ID)).isEmpty()
    }

    @Test
    fun `removing a selling plan group already marked deleted removes its remaining product option links`() {
        createSellingPlanGroupOnFaire(SELLING_PLAN_GROUP_EXTERNAL_ID, setOf("101", "102"))
        helper.markSellingPlanGroupDeleted(posLinkId, SELLING_PLAN_GROUP_EXTERNAL_ID)

        removeSellingPlanGroup(SELLING_PLAN_GROUP_EXTERNAL_ID)

        assertThat(helper.linkedOptionExternalIds(posLinkId, SELLING_PLAN_GROUP_EXTERNAL_ID)).isEmpty()
    }

    @Test
    fun `removing a selling plan group that Faire has no row for creates a deleted placeholder row`() {
        removeSellingPlanGroup("999")

        assertThat(helper.findGroup(posLinkId, "999")!!.deleted).isTrue()
        assertThat(helper.linkedOptionExternalIds(posLinkId, "999")).isEmpty()
    }

    private fun createSellingPlanGroupOnFaire(sellingPlanGroupExternalId: String, optionExternalIds: Set<String>) {
        transactor.callPrimary { session ->
            val sellingPlanGroupSaveSummary = persistor.saveSellingPlanGroups(
                session = session,
                dbPosLink = session.load(posLinkId),
                groups = listOf(
                    SellingPlanGroupData(
                        externalId = ExternalSellingPlanGroupId(sellingPlanGroupExternalId),
                        appId = null,
                        name = "Preorder",
                        merchantCode = "Preorder",
                        plans = listOf(
                            SellingPlanData(
                                externalId = ExternalSellingPlanId("plan-$sellingPlanGroupExternalId"),
                                name = "Plan",
                                category = null,
                                fulfillmentTrigger = null,
                                fulfillmentExactTime = null,
                            ),
                        ),
                    ),
                ),
                skipDeletedSellingPlanGroups = false,
            ).single()
            persistor.addProductOptionsToSellingPlanGroup(
                session = session,
                dbSellingPlanGroup = session.load(sellingPlanGroupSaveSummary.sellingPlanGroupId),
                productOptionIds = optionExternalIds.mapToSet { optionIds.getValue(it) },
            )
        }
    }

    private fun removeSellingPlanGroup(sellingPlanGroupExternalId: String) {
        posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            removeService.removeSellingPlanGroup(ExternalSellingPlanGroupId(sellingPlanGroupExternalId))
        }
    }
}
