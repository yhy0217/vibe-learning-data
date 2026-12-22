package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.mapToSet
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.toId
import com.faire.scenario.TestScenarioModule
import com.faire.scenario.TestScenarioRunner
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductFixtures
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanGroupLinksTestScenario.Companion.FIRST_OPTION_ID
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanGroupLinksTestScenario.Companion.SECOND_OPTION_ID
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanGroupLinksTestScenario.Companion.THIRD_OPTION_ID
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val OTHER_GROUP_ID = "other-group"
private const val MISSING_ID = Long.MAX_VALUE

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifySellingPlanGroupLinksTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(TestBrandsShopifyModule())
            install(TestScenarioModule)
        }
    }

    @Inject
    private lateinit var persistor: ShopifySellingPlanGroupPersistor

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var fixtures: SellingPlanGroupLinkFixtures

    @Inject
    private lateinit var posProductFixtures: PosProductFixtures

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var shopifySellingPlanGroupLinksTestScenarioFactory: ShopifySellingPlanGroupLinksTestScenario.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var groupId: Id<DbShopifySellingPlanGroup>
    private lateinit var optionsByExternalId: Map<String, Id<DbPosProductOption>>

    @BeforeEach
    fun setUp() {
        val scenario = testScenarioRunner.setup(shopifySellingPlanGroupLinksTestScenarioFactory)
        groupId = scenario.groupId
        optionsByExternalId = scenario.optionsByExternalId
        jobPublisher.reset()
        eventBus.reset()
    }

    @Test
    fun `an empty group set removes the options memberships`() {
        addToGroup(setOf(FIRST_OPTION_ID, SECOND_OPTION_ID))
        val originalIds = linkIds()

        updateGroups(FIRST_OPTION_ID, setOf())

        assertThat(linkIds()).isEqualTo(mapOf(SECOND_OPTION_ID to originalIds.getValue(SECOND_OPTION_ID)))
    }

    @Test
    fun `missing supplied groups are skipped while valid groups are linked`() {
        updateGroups(FIRST_OPTION_ID, setOf(groupId, MISSING_ID.toId()))

        assertThat(linkIds().keys).containsExactly(FIRST_OPTION_ID)
    }

    @Test
    fun `only missing supplied groups leave memberships empty`() {
        updateGroups(FIRST_OPTION_ID, setOf(MISSING_ID.toId()))

        assertThat(linkIds()).isEmpty()
    }

    @Test
    fun `deleted groups are skipped without raising their version`() {
        markGroupDeleted()
        val groupVersionBefore = version(groupId)

        updateGroups(FIRST_OPTION_ID, setOf(groupId))

        assertThat(linkIds()).isEmpty()
        assertThat(version(groupId)).isEqualTo(groupVersionBefore)
    }

    @Test
    fun `an option leaving a deleted group keeps its link only while deleted groups are skipped`() {
        updateGroups(FIRST_OPTION_ID, setOf(groupId))
        markGroupDeleted()

        updateGroups(FIRST_OPTION_ID, setOf(), skipDeletedSellingPlanGroups = true)
        assertThat(linkIds()).isNotEmpty()

        updateGroups(FIRST_OPTION_ID, setOf(), skipDeletedSellingPlanGroups = false)
        assertThat(linkIds()).isEmpty()
    }

    @Test
    fun `groups from another pos link get no rows`() {
        val otherGroupId = transactor.callPrimary { session ->
            val dbSellingPlanGroup = session.load(groupId)
            val dbOtherPosLink = posLinkFactory.create(session, posType = dbSellingPlanGroup.posLink.posType, linkingData = null)
            fixtures.createGroup(session, dbOtherPosLink, OTHER_GROUP_ID, dbSellingPlanGroup).id
        }

        updateGroups(FIRST_OPTION_ID, setOf(otherGroupId))

        assertThat(memberships()).isEmpty()
    }

    @Test
    fun `one option can join multiple groups without changing unrelated option links`() {
        addToGroup(setOf(FIRST_OPTION_ID))
        val originalIds = linkIds()
        val otherGroupId = createOtherGroup()

        updateGroups(SECOND_OPTION_ID, setOf(groupId, otherGroupId))

        assertThat(memberships()).containsExactlyInAnyOrderElementsOf(
            listOf(
                groupId to optionsByExternalId.getValue(FIRST_OPTION_ID),
                groupId to optionsByExternalId.getValue(SECOND_OPTION_ID),
                otherGroupId to optionsByExternalId.getValue(SECOND_OPTION_ID),
            ),
        )
        assertThat(linkIds().getValue(FIRST_OPTION_ID)).isEqualTo(originalIds.getValue(FIRST_OPTION_ID))
    }

    @Test
    fun `an options memberships are replaced by the target groups`() {
        addToGroup(setOf(FIRST_OPTION_ID))
        val otherGroupId = createOtherGroup()

        updateGroups(FIRST_OPTION_ID, setOf(otherGroupId))

        assertThat(memberships()).containsExactly(otherGroupId to optionsByExternalId.getValue(FIRST_OPTION_ID))
    }

    @Test
    fun `updating to the same groups twice keeps existing rows`() {
        addToGroup(setOf(FIRST_OPTION_ID))
        val originalFirstLinkId = linkIds().getValue(FIRST_OPTION_ID)

        updateGroups(SECOND_OPTION_ID, setOf(groupId))
        val originalSecondLinkId = linkIds().getValue(SECOND_OPTION_ID)
        updateGroups(SECOND_OPTION_ID, setOf(groupId))

        assertThat(linkIds().keys).containsExactlyInAnyOrder(FIRST_OPTION_ID, SECOND_OPTION_ID)
        assertThat(linkIds().getValue(FIRST_OPTION_ID)).isEqualTo(originalFirstLinkId)
        assertThat(linkIds().getValue(SECOND_OPTION_ID)).isEqualTo(originalSecondLinkId)
    }

    @Test
    fun `adding a set of options creates one row per option`() {
        addToGroup(setOf(FIRST_OPTION_ID, THIRD_OPTION_ID))

        assertThat(linkIds().keys).containsExactlyInAnyOrder(FIRST_OPTION_ID, THIRD_OPTION_ID)
    }

    @Test
    fun `adding options to a deleted group creates no rows`() {
        transactor.callPrimary { session ->
            val dbSellingPlanGroup = session.load(groupId)
            dbSellingPlanGroup.deleted = true
            session.update(dbSellingPlanGroup)
        }

        addToGroup(setOf(FIRST_OPTION_ID))

        assertThat(linkIds()).isEmpty()
    }

    @Test
    fun `deleted options are not added to a group`() {
        transactor.callPrimary { session ->
            val dbOption = session.load(optionsByExternalId.getValue(SECOND_OPTION_ID))
            dbOption.delete()
            session.update(dbOption)
        }

        addToGroup(setOf(FIRST_OPTION_ID, SECOND_OPTION_ID))

        assertThat(linkIds().keys).containsExactly(FIRST_OPTION_ID)
    }

    @Test
    fun `unknown options and options from another pos link are dropped`() {
        val otherLinkOptionId = transactor.callPrimary { session ->
            val dbSellingPlanGroup = session.load(groupId)
            val dbOtherPosLink = posLinkFactory.create(session, posType = dbSellingPlanGroup.posLink.posType, linkingData = null)
            val dbOtherProduct = posProductFixtures.createProduct(session, dbOtherPosLink, "other-product")
            posProductFixtures.createOption(
                session = session,
                dbPosLink = dbOtherPosLink,
                dbPosProduct = dbOtherProduct,
                externalId = "other-option",
            ).id
        }

        transactor.callPrimary { session ->
            persistor.addProductOptionsToSellingPlanGroup(
                session = session,
                dbSellingPlanGroup = session.load(groupId),
                productOptionIds = setOf(
                    optionsByExternalId.getValue(FIRST_OPTION_ID),
                    otherLinkOptionId,
                    MISSING_ID.toId(),
                ),
            )
        }

        assertThat(linkIds().keys).containsExactly(FIRST_OPTION_ID)
    }

    @Test
    fun `options already in the group are skipped`() {
        addToGroup(setOf(FIRST_OPTION_ID))
        val originalIds = linkIds()

        addToGroup(setOf(FIRST_OPTION_ID, SECOND_OPTION_ID))

        assertThat(linkIds().keys).containsExactlyInAnyOrder(FIRST_OPTION_ID, SECOND_OPTION_ID)
        assertThat(linkIds().getValue(FIRST_OPTION_ID)).isEqualTo(originalIds.getValue(FIRST_OPTION_ID))
    }

    @Test
    fun `adding an empty set of options creates no rows`() {
        addToGroup(setOf())

        assertThat(linkIds()).isEmpty()
    }

    @Test
    fun `removing a set of options soft deletes exactly those rows`() {
        addToGroup(optionsByExternalId.keys)
        val originalIds = linkIds()

        removeFromGroup(setOf(FIRST_OPTION_ID, THIRD_OPTION_ID))

        assertThat(linkIds()).isEqualTo(mapOf(SECOND_OPTION_ID to originalIds.getValue(SECOND_OPTION_ID)))
        assertThat(deletedLinkIds()).isEqualTo(originalIds - SECOND_OPTION_ID)
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                ShopifySellingPlanGroupProductOptionQueries.findByGroupIdAndPosProductOptionIds(
                    session = session,
                    groupId = groupId,
                    optionIds = optionsByExternalId.values.toSet(),
                ).map { dbLink -> dbLink.id },
            ).containsExactly(originalIds.getValue(SECOND_OPTION_ID))
        }
    }

    @Test
    fun `adding a removed option back restores its soft deleted row`() {
        addToGroup(setOf(FIRST_OPTION_ID))
        val originalIds = linkIds()
        removeFromGroup(setOf(FIRST_OPTION_ID))

        addToGroup(setOf(FIRST_OPTION_ID))

        assertThat(linkIds()).isEqualTo(originalIds)
        assertThat(deletedLinkIds()).isEmpty()
    }

    @Test
    fun `updating an option back into a group it left restores its soft deleted row`() {
        addToGroup(setOf(FIRST_OPTION_ID))
        val originalIds = linkIds()
        updateGroups(FIRST_OPTION_ID, setOf())

        updateGroups(FIRST_OPTION_ID, setOf(groupId))

        assertThat(linkIds()).isEqualTo(originalIds)
        assertThat(deletedLinkIds()).isEmpty()
    }

    @Test
    fun `removing options that are not in the group is ignored`() {
        addToGroup(setOf(FIRST_OPTION_ID))
        val originalIds = linkIds()

        removeFromGroup(setOf(SECOND_OPTION_ID))

        assertThat(linkIds()).isEqualTo(originalIds)
    }

    @Test
    fun `marking a group deleted flags the group and its plans and leaves its rows`() {
        addToGroup(optionsByExternalId.keys)
        val originalIds = linkIds()

        transactor.callPrimary { session ->
            persistor.markSellingPlanGroupDeleted(session, session.load(groupId))
        }

        assertThat(linkIds()).isEqualTo(originalIds)
        transactor.callPrimaryReadOnly { session ->
            assertThat(session.load(groupId).deleted).isTrue()
            assertThat(ShopifySellingPlanQueries.findByGroupId(session, groupId).single().deleted).isTrue()
        }
    }

    @Test
    fun `moving an option between groups raises the version of both groups`() {
        val otherGroupId = createOtherGroup()
        updateGroups(FIRST_OPTION_ID, setOf(groupId))
        val groupVersionBefore = version(groupId)
        val otherGroupVersionBefore = version(otherGroupId)

        updateGroups(FIRST_OPTION_ID, setOf(otherGroupId))

        assertThat(version(groupId)).isGreaterThan(groupVersionBefore)
        assertThat(version(otherGroupId)).isGreaterThan(otherGroupVersionBefore)
    }

    private fun markGroupDeleted() {
        transactor.callPrimary { session ->
            val dbSellingPlanGroup = session.load(groupId)
            dbSellingPlanGroup.deleted = true
            session.update(dbSellingPlanGroup)
        }
    }

    private fun version(sellingPlanGroupId: Id<DbShopifySellingPlanGroup>): Long {
        return transactor.callPrimaryReadOnly { session -> session.load(sellingPlanGroupId).version }
    }

    private fun updateGroups(
        optionExternalId: String,
        groupIds: Set<Id<DbShopifySellingPlanGroup>>,
        skipDeletedSellingPlanGroups: Boolean = true,
    ) {
        transactor.callPrimary { session ->
            persistor.updateSellingPlanGroupsLinkedToProductOptions(
                session = session,
                sellingPlanGroupIdsByDbOption = mapOf(session.load(optionsByExternalId.getValue(optionExternalId)) to groupIds),
                skipDeletedSellingPlanGroups = skipDeletedSellingPlanGroups,
            )
        }
    }

    private fun createOtherGroup(): Id<DbShopifySellingPlanGroup> {
        return transactor.callPrimary { session ->
            val dbSellingPlanGroup = session.load(groupId)
            fixtures.createGroup(session, dbSellingPlanGroup.posLink, OTHER_GROUP_ID, dbSellingPlanGroup).id
        }
    }

    private fun memberships(): List<Pair<Id<DbShopifySellingPlanGroup>, Id<DbPosProductOption>>> {
        return transactor.callPrimaryReadOnly { session ->
            ShopifySellingPlanGroupProductOptionQueries.findByPosProductOptionIds(session, optionsByExternalId.values.toSet())
                .map { dbLink -> dbLink.sellingPlanGroup.id to dbLink.posProductOption.id }
        }
    }

    private fun addToGroup(externalIds: Set<String>) {
        transactor.callPrimary { session ->
            persistor.addProductOptionsToSellingPlanGroup(
                session = session,
                dbSellingPlanGroup = session.load(groupId),
                productOptionIds = externalIds.mapToSet { optionsByExternalId.getValue(it) },
            )
        }
    }

    private fun removeFromGroup(externalIds: Set<String>) {
        transactor.callPrimary { session ->
            persistor.removeProductOptionsFromSellingPlanGroup(
                session = session,
                dbSellingPlanGroup = session.load(groupId),
                productOptionIds = externalIds.mapToSet { optionsByExternalId.getValue(it) },
            )
        }
    }

    private fun linkIds(): Map<String, Id<DbShopifySellingPlanGroupProductOption>> {
        return transactor.callPrimaryReadOnly { session ->
            ShopifySellingPlanGroupProductOptionQueries.findByGroupId(session, groupId)
                .associate { dbLink -> dbLink.posProductOption.external_id to dbLink.id }
        }
    }

    private fun deletedLinkIds(): Map<String, Id<DbShopifySellingPlanGroupProductOption>> {
        return transactor.callPrimaryReadOnly { session ->
            ShopifySellingPlanGroupProductOptionQueries.findByGroupIdAndPosProductOptionIds(
                session = session,
                groupId = groupId,
                optionIds = optionsByExternalId.values.toSet(),
                excludeDeleted = false,
            )
                .filter { dbLink -> dbLink.deleted }
                .associate { dbLink -> dbLink.posProductOption.external_id to dbLink.id }
        }
    }
}
