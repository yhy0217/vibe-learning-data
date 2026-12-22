package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.listener.PosSyncEventJob
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.entities.SellingPlanGroup
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifySellingPlanGroupPullerServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var pullerService: ShopifySellingPlanGroupPullerService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var sellingPlanGroupsGraphQLClient: FakeSellingPlanGroupsGraphQLClient

    @Inject
    private lateinit var helper: ShopifySellingPlanGroupSyncTestHelper

    @Inject
    private lateinit var removeService: ShopifySellingPlanGroupRemoveService

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setUp() {
        val onboarded = helper.onboardSalesChannelBrand()
        posLinkToken = onboarded.posLinkToken
        posLinkId = onboarded.posLinkId
    }

    @Test
    fun `pull combines member product options with explicit options and removes options dropped in Shopify`() {
        helper.createProduct(posLinkId, "100", setOf("101", "102"))
        helper.createProduct(posLinkId, "200", setOf("201"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100), optionIds = setOf(201, 999))

        pull(group.id.toString())
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString()))
            .containsExactlyInAnyOrder("101", "102", "201")

        group.productIds.clear()
        pull(group.id.toString())
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).containsExactly("201")
    }

    @Test
    fun `deleted options are not linked`() {
        val optionIds = helper.createProduct(posLinkId, "100", setOf("101", "102"))
        transactor.callPrimary { session ->
            val dbOption = session.load(optionIds.getValue("102"))
            dbOption.delete()
            session.update(dbOption)
        }
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))

        pull(group.id.toString())

        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).containsExactly("101")
    }

    @Test
    fun `an option soft-deleted on a live product-level member loses its row`() {
        val optionIds = helper.createProduct(posLinkId, "100", setOf("101", "102"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))
        pull(group.id.toString())
        transactor.callPrimary { session ->
            val dbOption = session.load(optionIds.getValue("102"))
            dbOption.delete()
            session.update(dbOption)
        }

        pull(group.id.toString())

        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).containsExactly("101")
    }

    @Test
    fun `an option that is both a variant-level member and on a product-level member has one row`() {
        helper.createProduct(posLinkId, "100", setOf("101", "102"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100), optionIds = setOf(101))

        pull(group.id.toString())

        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).containsExactlyInAnyOrder("101", "102")
    }

    @Test
    fun `pull reads more than one product and option page without restarting a completed cursor`() {
        helper.createProduct(posLinkId, "251", setOf("1001"))
        helper.createProduct(posLinkId, "500", setOf("2501"))
        val group = helper.addSellingPlanGroupOnShopify(
            productIds = (1L..251L).toSet(),
            optionIds = (2001L..2501L).toSet(),
        )

        pull(group.id.toString())

        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).containsExactlyInAnyOrder("1001", "2501")
        assertThat(sellingPlanGroupsGraphQLClient.groupFetchCalls.get()).isEqualTo(3)
    }

    @Test
    fun `a group missing in Shopify with no local row leaves only a deleted placeholder`() {
        pull("999")

        assertThat(helper.findGroup(posLinkId, "999")!!.deleted).isTrue()
        assertThat(helper.linkedOptionExternalIds(posLinkId, "999")).isEmpty()
    }

    @Test
    fun `a selling plan group missing in Shopify is marked deleted with its selling plans and loses its product option links`() {
        helper.createProduct(posLinkId, "100", setOf("101", "102", "103"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))
        pull(group.id.toString())
        sellingPlanGroupsGraphQLClient.remove(PosTestDefaults.MERCHANT_ID, group.id)

        val pullResult = pull(group.id.toString())

        assertThat(pullResult).isEqualTo(ShopifySellingPlanGroupPullResult.DONE)
        assertThat(helper.findGroup(posLinkId, group.id.toString())!!.deleted).isTrue()
        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(
                session = session,
                posLinkId = posLinkId,
                externalId = ExternalSellingPlanGroupId(group.id.toString()),
            )!!
            assertThat(ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id)).allSatisfy { dbSellingPlan ->
                assertThat(dbSellingPlan.deleted).isTrue()
            }
        }
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).isEmpty()
    }

    @Test
    fun `a product pull link written after the version read defers the pull and keeps the new link`() {
        helper.createProduct(posLinkId, "100", setOf("101"))
        val newOptionIds = helper.createProduct(posLinkId, "200", setOf("201"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))
        pull(group.id.toString())
        sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = {
            sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = null
            helper.linkOptionLikeProductPull(posLinkId, newOptionIds.getValue("201"), group.id.toString())
        }

        val pullResult = pull(group.id.toString())

        assertThat(pullResult).isEqualTo(ShopifySellingPlanGroupPullResult.DEFERRED)
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).containsExactlyInAnyOrder("101", "201")
    }

    @Test
    fun `a group the product pull creates after the version read defers the pull before any link is written`() {
        helper.createProduct(posLinkId, "100", setOf("101"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))
        sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = {
            sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = null
            helper.createGroupLikeProductPull(posLinkId, group.id.toString())
        }

        val pullResult = pull(group.id.toString())

        assertThat(pullResult).isEqualTo(ShopifySellingPlanGroupPullResult.DEFERRED)
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).isEmpty()
    }

    @Test
    fun `a group the product pull saves after the version read defers the pull without writing the group again`() {
        helper.createProduct(posLinkId, "100", setOf("101"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))
        pull(group.id.toString())
        val versionBeforeProductPull = helper.findGroup(posLinkId, group.id.toString())!!.version
        sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = {
            sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = null
            helper.createGroupLikeProductPull(posLinkId, group.id.toString())
        }

        val pullResult = pull(group.id.toString())

        assertThat(pullResult).isEqualTo(ShopifySellingPlanGroupPullResult.DEFERRED)
        assertThat(helper.findGroup(posLinkId, group.id.toString())!!.version).isEqualTo(versionBeforeProductPull + 1)
    }

    @Test
    fun `a delete for a group with no row that arrives after the version read defers the pull and keeps the placeholder deleted`() {
        helper.createProduct(posLinkId, "100", setOf("101"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))
        sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = {
            sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = null
            removeService.removeSellingPlanGroup(ExternalSellingPlanGroupId(group.id.toString()))
        }

        val pullResult = pull(group.id.toString())

        assertThat(pullResult).isEqualTo(ShopifySellingPlanGroupPullResult.DEFERRED)
        assertThat(helper.findGroup(posLinkId, group.id.toString())!!.deleted).isTrue()
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).isEmpty()
    }

    @Test
    fun `a pull with several chunks writes every chunk without deferring itself`() {
        helper.createProduct(posLinkId, "100", setOf("101", "102"))
        helper.createProduct(posLinkId, "200", setOf("201", "202"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100, 200))

        val pullResult = pull(group.id.toString())

        assertThat(pullResult).isEqualTo(ShopifySellingPlanGroupPullResult.DONE)
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString()))
            .containsExactlyInAnyOrder("101", "102", "201", "202")
    }

    @Test
    fun `a second pull of an existing group with several chunks writes every chunk without deferring itself`() {
        helper.createProduct(posLinkId, "100", setOf("101"))
        helper.createProduct(posLinkId, "200", setOf("201", "202"))
        helper.createProduct(posLinkId, "300", setOf("301", "302"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))
        pull(group.id.toString())
        group.productIds.addAll(setOf(200, 300))

        val pullResult = pull(group.id.toString())

        assertThat(pullResult).isEqualTo(ShopifySellingPlanGroupPullResult.DONE)
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString()))
            .containsExactlyInAnyOrder("101", "201", "202", "301", "302")
    }

    @Test
    fun `a pull that renames an existing group and writes several chunks does not defer itself`() {
        helper.createProduct(posLinkId, "100", setOf("101"))
        helper.createProduct(posLinkId, "200", setOf("201", "202"))
        helper.createProduct(posLinkId, "300", setOf("301", "302"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))
        pull(group.id.toString())
        group.name = "Renamed preorder"
        group.productIds.addAll(setOf(200, 300))

        val pullResult = pull(group.id.toString())

        assertThat(pullResult).isEqualTo(ShopifySellingPlanGroupPullResult.DONE)
        assertThat(helper.findGroup(posLinkId, group.id.toString())!!.name).isEqualTo("Renamed preorder")
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString()))
            .containsExactlyInAnyOrder("101", "201", "202", "301", "302")
    }

    @Test
    fun `a previously deleted group that Shopify still has is restored`() {
        helper.createProduct(posLinkId, "100", setOf("101"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))
        pull(group.id.toString())
        helper.markSellingPlanGroupDeleted(posLinkId, group.id.toString())

        pull(group.id.toString())

        assertThat(helper.findGroup(posLinkId, group.id.toString())!!.deleted).isFalse()
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).containsExactly("101")
    }

    @Test
    fun `a first pull fires selling plans updated events for every linked product`() {
        val sellingPlanGroup = createProductsInSellingPlanGroup()

        pull(sellingPlanGroup.id.toString())

        assertThat(helper.findSellingPlansUpdatedProductExternalIds(jobPublisher.takePublishedJobs<PosSyncEventJob>()).toSet())
            .containsExactlyInAnyOrder("100", "200")
    }

    @Test
    fun `a pull with no selling plan group changes fires no product events`() {
        val sellingPlanGroup = createProductsInSellingPlanGroup()
        pull(sellingPlanGroup.id.toString())
        jobPublisher.clearAllJobs()

        pull(sellingPlanGroup.id.toString())

        assertThat(jobPublisher.takePublishedJobs<PosSyncEventJob>()).isEmpty()
    }

    @Test
    fun `a pull that changes a selling plan and unlinks a product fires events for every linked product`() {
        val sellingPlanGroup = createProductsInSellingPlanGroup()
        pull(sellingPlanGroup.id.toString())
        jobPublisher.clearAllJobs()
        sellingPlanGroup.plans.single().name = "Updated plan"
        sellingPlanGroup.productIds.remove(100)

        pull(sellingPlanGroup.id.toString())

        assertThat(helper.findSellingPlansUpdatedProductExternalIds(jobPublisher.takePublishedJobs<PosSyncEventJob>()).toSet())
            .containsExactlyInAnyOrder("100", "200")
    }

    @Test
    fun `a failed selling plans updated publish fails the pull after the chunk commits`() {
        val sellingPlanGroup = createProductsInSellingPlanGroup()
        jobPublisher.beforeNextPublish { throw IllegalStateException("Publish failed") }

        assertThatThrownBy { pull(sellingPlanGroup.id.toString()) }.hasMessage("Publish failed")

        assertThat(helper.linkedOptionExternalIds(posLinkId, sellingPlanGroup.id.toString())).isNotEmpty()
    }

    private fun createProductsInSellingPlanGroup(): SellingPlanGroup {
        helper.createProduct(posLinkId, "100", setOf("101", "102"))
        helper.createProduct(posLinkId, "200", setOf("201"))
        val sellingPlanGroup = helper.addSellingPlanGroupOnShopify(productIds = setOf(100, 200))
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()
        return sellingPlanGroup
    }

    private fun pull(groupExternalId: String): ShopifySellingPlanGroupPullResult {
        return posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            pullerService.pullSellingPlanGroup(ExternalSellingPlanGroupId(groupExternalId))
        }
    }
}
