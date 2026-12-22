package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.BLACKLIST
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.NoopJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BlacklistRequest.BlacklistAction
import com.faire.shop_integration.faire.brand.DbFaireBrandBlacklistTable
import com.faire.shop_integration.faire.brand.FaireBrandBlacklistQueries
import com.faire.shop_integration.link.brand.UnlinkBrandShopifySalesChannelJob.Reason.BRAND_BLACKLISTED
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private data class ReplicaSnapshot(
    val brandToken: Token<BRAND>,
    val action: BlacklistAction,
    val deleted: Boolean,
    val sourceVersion: Long,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandBlacklistEventConsumerTest {
    private val jobPublisher = NoopJobPublisher()

    @MiskTestModule
    val module = Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<JobPublisher>().toInstance(jobPublisher)
            }
        },
    )

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var brandLinkManager: BrandLinkManager

    private val brandToken = Token.generate<BRAND>()
    private val userToken = Token.generate<USER>()

    @Test
    fun `replicates a brand blacklist event that has no retailer token`() {
        val blacklistToken = testSetupHelper.publishBrandBlacklistEvent(brandToken, version = 3L)

        val replica = findReplica(blacklistToken)
        assertThat(replica.brandToken).isEqualTo(brandToken)
        assertThat(replica.action).isEqualTo(BlacklistAction.ACTIVE_BRAND)
        assertThat(replica.deleted).isFalse()
        assertThat(replica.sourceVersion).isEqualTo(3L)
        assertThat(isBlacklistedFromBeingActive()).isTrue()
    }

    @Test
    fun `applies a newer event that removes the brand from the blacklist`() {
        val blacklistToken = testSetupHelper.publishBrandBlacklistEvent(brandToken, version = 1L)

        testSetupHelper.publishBrandBlacklistEvent(
            brandToken = brandToken,
            deleted = true,
            blacklistToken = blacklistToken,
            version = 2L,
        )

        val replica = findReplica(blacklistToken)
        assertThat(replica.deleted).isTrue()
        assertThat(replica.sourceVersion).isEqualTo(2L)
        assertThat(isBlacklistedFromBeingActive()).isFalse()
    }

    @Test
    fun `applies a newer event that puts the brand back on the blacklist`() {
        val blacklistToken = testSetupHelper.publishBrandBlacklistEvent(brandToken, deleted = true, version = 1L)

        testSetupHelper.publishBrandBlacklistEvent(brandToken, blacklistToken = blacklistToken, version = 2L)

        assertThat(findReplica(blacklistToken).deleted).isFalse()
        assertThat(isBlacklistedFromBeingActive()).isTrue()
    }

    @Test
    fun `ignores a stale event`() {
        val blacklistToken = testSetupHelper.publishBrandBlacklistEvent(brandToken, deleted = true, version = 5L)

        testSetupHelper.publishBrandBlacklistEvent(brandToken, blacklistToken = blacklistToken, version = 4L)

        val replica = findReplica(blacklistToken)
        assertThat(replica.deleted).isTrue()
        assertThat(replica.sourceVersion).isEqualTo(5L)
        assertThat(isBlacklistedFromBeingActive()).isFalse()
    }

    @Test
    fun `keeps a single row when the same event is consumed twice`() {
        val blacklistToken = testSetupHelper.publishBrandBlacklistEvent(brandToken, version = 1L)

        testSetupHelper.publishBrandBlacklistEvent(brandToken, blacklistToken = blacklistToken, version = 1L)

        assertThat(findReplicaTokensForBrand()).containsExactly(blacklistToken)
    }

    @Test
    fun `does not treat a blacklist action other than active brand as blacklisting the brand from being active`() {
        testSetupHelper.publishBrandBlacklistEvent(brandToken, action = BlacklistAction.MESSENGER_B2B)

        assertThat(findReplicaTokensForBrand()).hasSize(1)
        assertThat(isBlacklistedFromBeingActive()).isFalse()
    }

    @Test
    fun `publishes an unlink when a linked brand is blacklisted from being active`() {
        linkBrandToShopifySalesChannel()
        val brandLinkTokens = activeBrandLinkTokens()

        testSetupHelper.publishBrandBlacklistEvent(brandToken)

        assertThat(publishedUnlinkJobs()).containsExactly(
            UnlinkBrandShopifySalesChannelJob(brandToken, brandLinkTokens, BRAND_BLACKLISTED),
        )
    }

    @Test
    fun `does not publish an unlink for a blacklist action other than active brand`() {
        linkBrandToShopifySalesChannel()

        testSetupHelper.publishBrandBlacklistEvent(brandToken, action = BlacklistAction.MESSENGER_B2B)

        assertThat(publishedUnlinkJobs()).isEmpty()
    }

    @Test
    fun `does not publish an unlink when a linked brand is removed from the blacklist`() {
        linkBrandToShopifySalesChannel()

        testSetupHelper.publishBrandBlacklistEvent(brandToken, deleted = true)

        assertThat(publishedUnlinkJobs()).isEmpty()
    }

    @Test
    fun `does not publish an unlink when a blacklisted brand has no shopify link`() {
        testSetupHelper.createBrand(brandToken = brandToken)

        testSetupHelper.publishBrandBlacklistEvent(brandToken)

        assertThat(publishedUnlinkJobs()).isEmpty()
    }

    @Test
    fun `does not publish an unlink for a stale blacklist event`() {
        val blacklistToken = testSetupHelper.publishBrandBlacklistEvent(brandToken, deleted = true, version = 2L)
        linkBrandToShopifySalesChannel()

        testSetupHelper.publishBrandBlacklistEvent(brandToken, blacklistToken = blacklistToken, version = 1L)

        assertThat(publishedUnlinkJobs()).isEmpty()
    }

    private fun findReplica(blacklistToken: Token<BLACKLIST>): ReplicaSnapshot {
        return transactor.callPrimaryReadOnly { session ->
            val dbBlacklist = session.createYawnCriteria(DbFaireBrandBlacklistTable) { blacklists ->
                addEq(blacklists.token, blacklistToken)
            }.uniqueResult()!!
            ReplicaSnapshot(
                brandToken = dbBlacklist.brandToken,
                action = dbBlacklist.action,
                deleted = dbBlacklist.deleted,
                sourceVersion = dbBlacklist.sourceVersion,
            )
        }
    }

    private fun findReplicaTokensForBrand(): List<Token<BLACKLIST>> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbFaireBrandBlacklistTable) { blacklists ->
                addEq(blacklists.brandToken, brandToken)
            }.list().map { it.token }
        }
    }

    private fun isBlacklistedFromBeingActive(): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            FaireBrandBlacklistQueries.isBlacklistedFromBeingActive(session, brandToken)
        }
    }

    private fun publishedUnlinkJobs(): List<UnlinkBrandShopifySalesChannelJob> {
        return jobPublisher.takePublishedJobs()
    }

    private fun activeBrandLinkTokens(): List<Token<RETAILER_POS_BRAND_LINK>> {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findAllActiveByBrandToken(session, brandToken).map { it.token }
        }
    }

    private fun linkBrandToShopifySalesChannel() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        brandLinkManager.linkBrandToShopifySalesChannelPosLink(
            brandToken = brandToken,
            shopifyStoreId = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID),
            userToken = userToken,
        )
    }
}
