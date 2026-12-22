package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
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

private const val GROUP_ID = "100"
private const val PLAN_ID = "101"
private const val NEW_PLAN_ID = "102"
private const val GROUP_NAME = "Preorders"
private const val MERCHANT_CODE = "preorder"
private const val PLAN_NAME = "Ship later"
private const val APP_ID = "app"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifySellingPlanGroupPersistorTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var persistor: ShopifySellingPlanGroupPersistor

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testerBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setUp() {
        val tester = testerBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        posLinkId = transactor.callPrimaryReadOnly { session ->
            PosLinkQueries.findByToken(session, tester.posLinkToken!!).id
        }
    }

    @Test
    fun `creates the group and its plans`() {
        save(groupData())

        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(GROUP_ID))!!
            with(dbSellingPlanGroup) {
                assertThat(name).isEqualTo(GROUP_NAME)
                assertThat(merchantCode).isEqualTo(MERCHANT_CODE)
                assertThat(appId).isEqualTo(APP_ID)
                assertThat(deleted).isFalse()
            }
            val dbSellingPlan = ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id).single()
            with(dbSellingPlan) {
                assertThat(externalId).isEqualTo(PLAN_ID)
                assertThat(name).isEqualTo(PLAN_NAME)
                assertThat(category).isEqualTo(ShopifySellingPlanCategory.PRE_ORDER)
                assertThat(fulfillmentTrigger).isEqualTo(ShopifySellingPlanFulfillmentTrigger.EXACT_TIME)
                assertThat(fulfillmentExactTime).isEqualTo(Instant.parse("2027-01-01T00:00:00Z"))
                assertThat(deleted).isFalse()
            }
        }
    }

    @Test
    fun `creating a group without plans and saving the same data again reports no change`() {
        val data = groupData().copy(plans = listOf())
        save(data)
        val originalGroupVersion = groupVersion()

        val sellingPlanGroupSaveSummary = save(data)

        assertThat(sellingPlanGroupSaveSummary.groupOrPlansChanged).isFalse()
        assertThat(groupVersion()).isEqualTo(originalGroupVersion + 1)

        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(GROUP_ID))!!
            with(dbSellingPlanGroup) {
                assertThat(name).isEqualTo(data.name)
                assertThat(merchantCode).isEqualTo(data.merchantCode)
                assertThat(appId).isEqualTo(data.appId)
                assertThat(deleted).isFalse()
            }
            assertThat(ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id)).isEmpty()
        }
    }

    @Test
    fun `header only update changes the group without updating plans`() {
        val data = groupData()
        save(data)
        val originalVersions = versions()
        val updated = data.copy(name = "Updated group", merchantCode = "updated", appId = null)

        val sellingPlanGroupSaveSummary = save(updated)

        assertThat(sellingPlanGroupSaveSummary.groupOrPlansChanged).isTrue()
        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(GROUP_ID))!!
            with(dbSellingPlanGroup) {
                assertThat(name).isEqualTo(updated.name)
                assertThat(merchantCode).isEqualTo(updated.merchantCode)
                assertThat(appId).isNull()
            }
        }
        with(versions()) {
            assertThat(groupVersion).isGreaterThan(originalVersions.groupVersion)
            assertThat(planVersion).isEqualTo(originalVersions.planVersion)
        }
    }

    @Test
    fun `plan only update changes the plan without updating the group fields`() {
        val data = groupData()
        save(data)
        val originalVersions = versions()
        val updatedPlan = data.plans.single().copy(
            name = "Updated plan",
            category = ShopifySellingPlanCategory.SUBSCRIPTION,
            fulfillmentTrigger = null,
            fulfillmentExactTime = null,
        )
        val updated = data.copy(plans = listOf(updatedPlan))

        val sellingPlanGroupSaveSummary = save(updated)

        assertThat(sellingPlanGroupSaveSummary.groupOrPlansChanged).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(GROUP_ID))!!
            with(dbSellingPlanGroup) {
                assertThat(name).isEqualTo(updated.name)
                assertThat(merchantCode).isEqualTo(updated.merchantCode)
                assertThat(appId).isEqualTo(data.appId)
            }
            with(ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id).single()) {
                assertThat(name).isEqualTo(updatedPlan.name)
                assertThat(category).isEqualTo(updatedPlan.category)
                assertThat(fulfillmentTrigger).isNull()
                assertThat(fulfillmentExactTime).isNull()
            }
        }
        with(versions()) {
            assertThat(groupVersion).isEqualTo(originalVersions.groupVersion + 1)
            assertThat(planVersion).isGreaterThan(originalVersions.planVersion)
        }
    }

    @Test
    fun `adding a new plan to an existing group preserves the existing plan`() {
        val data = groupData()
        save(data)
        val originalVersions = versions()
        val newPlan = data.plans.single().copy(externalId = ExternalSellingPlanId(NEW_PLAN_ID), name = "$PLAN_NAME new")

        save(data.copy(plans = data.plans + newPlan))

        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(GROUP_ID))!!
            assertThat(dbSellingPlanGroup.version).isEqualTo(originalVersions.groupVersion + 1)
            val dbSellingPlans = ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id).associateBy { dbSellingPlan -> dbSellingPlan.externalId }
            assertThat(dbSellingPlans.keys).containsExactlyInAnyOrder(PLAN_ID, NEW_PLAN_ID)
            assertThat(dbSellingPlans.getValue(PLAN_ID).version).isEqualTo(originalVersions.planVersion)
            with(dbSellingPlans.getValue(NEW_PLAN_ID)) {
                assertThat(name).isEqualTo(newPlan.name)
                assertThat(deleted).isFalse()
            }
        }
    }

    @Test
    fun `identical data reports no change and only the fence raises the group version`() {
        val data = groupData()
        save(data)
        val originalVersions = versions()

        val sellingPlanGroupSaveSummary = save(data)

        assertThat(sellingPlanGroupSaveSummary.groupOrPlansChanged).isFalse()
        assertThat(versions()).isEqualTo(originalVersions.copy(groupVersion = originalVersions.groupVersion + 1))
    }

    @Test
    fun `removed plans are soft deleted and identical snapshots leave plans unchanged`() {
        val data = groupData()
        save(data)
        save(data.copy(plans = listOf()))
        val versionsAfterRemoval = versions()

        val sellingPlanGroupSaveSummary = save(data.copy(plans = listOf()))

        assertThat(sellingPlanGroupSaveSummary.groupOrPlansChanged).isFalse()
        assertThat(versions()).isEqualTo(versionsAfterRemoval.copy(groupVersion = versionsAfterRemoval.groupVersion + 1))

        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(GROUP_ID))!!
            assertThat(ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id).single().deleted).isTrue()
        }
    }

    @Test
    fun `reappearing groups and plans are undeleted without duplicates`() {
        val data = groupData()
        save(data)
        markGroupAndPlanDeleted()

        save(data)

        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.findByExternalIds(session, posLinkId, setOf(ExternalSellingPlanGroupId(GROUP_ID))).single()
            assertThat(dbSellingPlanGroup.deleted).isFalse()
            assertThat(ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id).single().deleted).isFalse()
        }
    }

    @Test
    fun `the product pull leaves a deleted group deleted and untouched`() {
        save(groupData())
        markGroupAndPlanDeleted()
        val versionsBeforeProductPull = versions()

        saveFromProductPull(groupData().copy(name = "Renamed"))

        assertThat(versions()).isEqualTo(versionsBeforeProductPull)
        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(GROUP_ID))!!
            assertThat(dbSellingPlanGroup.deleted).isTrue()
            assertThat(dbSellingPlanGroup.name).isEqualTo(GROUP_NAME)
        }
    }

    @Test
    fun `every product pull upsert of a live group raises its version, even with an unchanged snapshot`() {
        saveFromProductPull(groupData())
        val versionAfterCreate = versions().groupVersion

        saveFromProductPull(groupData())

        assertThat(versions().groupVersion).isGreaterThan(versionAfterCreate)
    }

    @Test
    fun `a save of a new group returns its committed version`() {
        val sellingPlanGroupSaveSummary = save(groupData())

        assertThat(sellingPlanGroupSaveSummary).isEqualTo(
            SellingPlanGroupSaveSummary(
                sellingPlanGroupId = groupId(),
                externalId = ExternalSellingPlanGroupId(GROUP_ID),
                versionAfterCommit = groupVersion(),
                groupOrPlansChanged = true,
            ),
        )
    }

    @Test
    fun `a save of an existing group returns its committed version`() {
        save(groupData())

        val changedSaveResult = save(groupData().copy(name = "Renamed"))
        assertThat(changedSaveResult.versionAfterCommit).isEqualTo(groupVersion())

        val unchangedSaveResult = save(groupData().copy(name = "Renamed"))
        assertThat(unchangedSaveResult.versionAfterCommit).isEqualTo(groupVersion())
    }

    @Test
    fun `a product pull save returns the committed version of each group`() {
        val createdSaveResult = saveFromProductPull(groupData())
        assertThat(createdSaveResult.versionAfterCommit).isEqualTo(groupVersion())

        val updatedSaveResult = saveFromProductPull(groupData())
        assertThat(updatedSaveResult).isEqualTo(
            SellingPlanGroupSaveSummary(
                sellingPlanGroupId = groupId(),
                externalId = ExternalSellingPlanGroupId(GROUP_ID),
                versionAfterCommit = groupVersion(),
                groupOrPlansChanged = false,
            ),
        )
    }

    private fun groupId(): Id<DbShopifySellingPlanGroup> {
        return transactor.callPrimaryReadOnly { session ->
            ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(GROUP_ID))!!.id
        }
    }

    private fun markGroupAndPlanDeleted() {
        transactor.callPrimary { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(GROUP_ID))!!
            dbSellingPlanGroup.deleted = true
            session.update(dbSellingPlanGroup)
            val dbSellingPlan = ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id).single()
            dbSellingPlan.deleted = true
            session.update(dbSellingPlan)
        }
    }

    private fun saveFromProductPull(data: SellingPlanGroupData): SellingPlanGroupSaveSummary {
        return transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findById(session, posLinkId)!!
            persistor.saveSellingPlanGroups(session, dbPosLink, listOf(data), skipDeletedSellingPlanGroups = true)
                .single()
        }
    }

    private fun versions(): RowVersions {
        return transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(GROUP_ID))!!
            RowVersions(
                groupVersion = dbSellingPlanGroup.version,
                planVersion = ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id).single().version,
            )
        }
    }

    private fun groupVersion(): Long {
        return transactor.callPrimaryReadOnly { session ->
            ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(GROUP_ID))!!.version
        }
    }

    private fun save(data: SellingPlanGroupData): SellingPlanGroupSaveSummary {
        return transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findById(session, posLinkId)!!
            persistor.saveSellingPlanGroups(session, dbPosLink, listOf(data), skipDeletedSellingPlanGroups = false).single()
        }
    }

    private data class RowVersions(val groupVersion: Long, val planVersion: Long)

    private fun groupData(): SellingPlanGroupData {
        return SellingPlanGroupData(
            externalId = ExternalSellingPlanGroupId(GROUP_ID),
            appId = APP_ID,
            name = GROUP_NAME,
            merchantCode = MERCHANT_CODE,
            plans = listOf(
                SellingPlanData(
                    externalId = ExternalSellingPlanId(PLAN_ID),
                    name = PLAN_NAME,
                    category = ShopifySellingPlanCategory.PRE_ORDER,
                    fulfillmentTrigger = ShopifySellingPlanFulfillmentTrigger.EXACT_TIME,
                    fulfillmentExactTime = Instant.parse("2027-01-01T00:00:00Z"),
                ),
            ),
        )
    }
}
