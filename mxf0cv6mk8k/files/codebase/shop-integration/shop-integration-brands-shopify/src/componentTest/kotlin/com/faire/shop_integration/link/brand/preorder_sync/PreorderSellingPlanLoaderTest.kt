package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderSellingPlan
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.shopify.selling_plan.DbShopifySellingPlan
import com.faire.shop_integration.syncpos.shopify.selling_plan.DbShopifySellingPlanGroup
import com.faire.shop_integration.syncpos.shopify.selling_plan.DbShopifySellingPlanGroupProductOption
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanCategory
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanFulfillmentTrigger
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

private const val PREORDER_GROUP_ID = "preorder-group"
private const val PREORDER_PLAN_ID = "preorder-plan"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSellingPlanLoaderTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var optionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var sellingPlanGroupFactory: DbShopifySellingPlanGroup.Factory

    @Inject
    private lateinit var sellingPlanFactory: DbShopifySellingPlan.Factory

    @Inject
    private lateinit var sellingPlanGroupProductOptionFactory: DbShopifySellingPlanGroupProductOption.Factory

    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        posLinkId = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester().posLinkId!!
    }

    @Test
    fun `gives options only the undeleted preorder plans of their undeleted groups`() {
        val exactTime = Instant.parse("2027-03-01T00:00:00Z")
        val optionIds = transactor.callPrimary { session ->
            val dbProduct = createProduct(session)
            val preorderGroup = createGroup(session, PREORDER_GROUP_ID)
            createPlan(
                session = session,
                dbGroup = preorderGroup,
                externalId = PREORDER_PLAN_ID,
                category = ShopifySellingPlanCategory.PRE_ORDER,
                fulfillmentTrigger = ShopifySellingPlanFulfillmentTrigger.EXACT_TIME,
                fulfillmentExactTime = exactTime,
            )
            val subscriptionGroup = createGroup(session, "subscription-group")
            createPlan(session, subscriptionGroup, "subscription-plan", ShopifySellingPlanCategory.SUBSCRIPTION)
            val deletedGroup = createGroup(session, "deleted-group").apply { deleted = true }
            createPlan(session, deletedGroup, "deleted-group-plan", ShopifySellingPlanCategory.PRE_ORDER)
            val deletedPlanGroup = createGroup(session, "deleted-plan-group")
            createPlan(session, deletedPlanGroup, "deleted-plan", ShopifySellingPlanCategory.PRE_ORDER)
                .deleted = true

            mapOf(
                "preorder" to createOption(session, dbProduct, groups = listOf(subscriptionGroup, preorderGroup)),
                "subscription" to createOption(session, dbProduct, groups = listOf(subscriptionGroup)),
                "deleted group" to createOption(session, dbProduct, groups = listOf(deletedGroup)),
                "deleted plan" to createOption(session, dbProduct, groups = listOf(deletedPlanGroup)),
                "no group" to createOption(session, dbProduct, groups = listOf()),
                "deleted link" to createOption(session, dbProduct, deletedLinkGroups = listOf(preorderGroup)),
            ).mapValues { (_, dbOption) -> dbOption.id }
        }

        val plansByOptionId = loadSellingPlansByOptionId(optionIds.values.toSet())

        assertThat(plansByOptionId.getValue(optionIds.getValue("preorder"))).containsExactly(
            PreorderSellingPlan(
                name = PREORDER_PLAN_ID,
                fulfillmentTrigger = ShopifySellingPlanFulfillmentTrigger.EXACT_TIME,
                fulfillmentExactTime = exactTime,
            ),
        )
        assertThat(plansByOptionId.filterKeys { it != optionIds.getValue("preorder") }.values).allSatisfy { plans ->
            assertThat(plans).isEmpty()
        }
    }

    @Test
    fun `gives an option the preorder plans of every preorder group it is in`() {
        val optionId = transactor.callPrimary { session ->
            val dbProduct = createProduct(session)
            val dbGroups = listOf(PREORDER_GROUP_ID, "other-preorder-group").map { groupExternalId ->
                val dbGroup = createGroup(session, groupExternalId)
                createPlan(session, dbGroup, "$groupExternalId-first-plan", ShopifySellingPlanCategory.PRE_ORDER)
                createPlan(session, dbGroup, "$groupExternalId-second-plan", ShopifySellingPlanCategory.PRE_ORDER)
                dbGroup
            }
            createOption(session, dbProduct, groups = dbGroups).id
        }

        val preorderSellingPlans = loadSellingPlansByOptionId(setOf(optionId)).getValue(optionId)

        assertThat(preorderSellingPlans.map { it.name }).containsExactlyInAnyOrder(
            "$PREORDER_GROUP_ID-first-plan",
            "$PREORDER_GROUP_ID-second-plan",
            "other-preorder-group-first-plan",
            "other-preorder-group-second-plan",
        )
    }

    private fun loadSellingPlansByOptionId(
        posProductOptionIds: Set<Id<DbPosProductOption>>,
    ): Map<Id<DbPosProductOption>, List<PreorderSellingPlan>> {
        return transactor.callPrimaryReadOnly { session ->
            PreorderSellingPlanLoader.loadSellingPlansByOptionId(session, posProductOptionIds)
        }
    }

    private fun createProduct(session: WriteSession): DbPosProduct {
        return session.save(
            DbPosProduct(session.load(posLinkId), "product-${Id.generate<DbPosProduct>().id}").apply {
                external_updated_at = clock.currentInstant()
                transientJson = "{}"
            },
        )
    }

    private fun createOption(
        session: WriteSession,
        dbProduct: DbPosProduct,
        groups: List<DbShopifySellingPlanGroup> = listOf(),
        deletedLinkGroups: List<DbShopifySellingPlanGroup> = listOf(),
    ): DbPosProductOption {
        val dbOption = session.save(
            optionFactory.createInstance(
                dbPosLink = session.load(posLinkId),
                dbPosProduct = dbProduct,
                externalId = "option-${Id.generate<DbPosProductOption>().id}",
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            ),
        )
        for (dbGroup in groups) {
            sellingPlanGroupProductOptionFactory.create(session, dbGroup, dbOption)
        }
        for (dbGroup in deletedLinkGroups) {
            sellingPlanGroupProductOptionFactory.create(session, dbGroup, dbOption).deleted = true
        }
        return dbOption
    }

    private fun createGroup(session: WriteSession, externalId: String): DbShopifySellingPlanGroup {
        return sellingPlanGroupFactory.create(
            session = session,
            dbPosLink = session.load(posLinkId),
            externalId = externalId,
            name = externalId,
            merchantCode = externalId,
            appId = null,
        )
    }

    private fun createPlan(
        session: WriteSession,
        dbGroup: DbShopifySellingPlanGroup,
        externalId: String,
        category: ShopifySellingPlanCategory,
        fulfillmentTrigger: ShopifySellingPlanFulfillmentTrigger? = null,
        fulfillmentExactTime: Instant? = null,
    ): DbShopifySellingPlan {
        return sellingPlanFactory.create(
            session = session,
            dbPosLink = session.load(posLinkId),
            dbSellingPlanGroup = dbGroup,
            externalId = externalId,
            name = externalId,
            category = category,
            fulfillmentTrigger = fulfillmentTrigger,
            fulfillmentExactTime = fulfillmentExactTime,
        )
    }
}
