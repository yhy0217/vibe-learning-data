package com.faire.shop_integration.faire.brand.sync.out_of_stock_policy

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.NoopJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.toId
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.shop_integration.faire.brand.DbFaireBrand
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.reflect.KProperty

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class BrandOutOfStockPolicyChangedPosSyncEventListenerTest {
    private val transactor = mockk<Transactor>(relaxed = true)
    private val jobPublisher = NoopJobPublisher()
    private val posLinkScoping = mockk<PosLinkScoping>(relaxed = true)
    private val settings = mockk<Settings>(relaxed = true)
    private val session = mockk<ReadSession>()

    private val listener = BrandOutOfStockPolicyChangedPosSyncEventListener(
        transactor = transactor,
        jobPublisher = jobPublisher,
        posLinkScoping = posLinkScoping,
        settings = settings,
    )

    private val posLinkToken = "rposl_123".toToken<RETAILER_POS_LINK>()
    private val brandLinkToken = "rposbl_123".toToken<RETAILER_POS_BRAND_LINK>()
    private val brandToken = "b_123".toToken<BRAND>()
    private val posProductId = 456.toId<DbPosProduct>()
    private val optionId = 123.toId<DbPosProductOption>()

    private val mockBrandLink = mockk<DbBrandLink>(relaxed = true)

    @BeforeEach
    fun setUp() {
        mockkObject(BrandLinkQueries)

        every {
            posLinkScoping.inTokenScopedContext<Unit>(posLinkToken, true, any())
        } answers {
            val block = thirdArg<() -> Unit>()
            block()
        }

        every { transactor.callReplicaReadOnly<Unit>(any()) } answers {
            val block = firstArg<(ReadSession) -> Unit>()
            block(session)
        }

        val mockFaireBrand = mockk<DbFaireBrand>(relaxed = true) {
            every { token } returns brandToken
        }
        every { mockBrandLink.token } returns brandLinkToken
        every { mockBrandLink.faire_brand } returns mockFaireBrand
        every { mockBrandLink.outOfStockPolicySync } returns true
        every { BrandLinkQueries.findActiveByPosLinkToken(any(), any()) } returns mockBrandLink

        every { settings.get(brandToken, ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918) } returns true
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandLinkQueries)
    }

    @Test
    fun `publishes a push when an option policy changes`() {
        onPosProductUpdated(updatedOptionChangeSet(DbPosProductOption::sellsWhenOutOfStock, oldValue = false, newValue = true))

        val job = jobPublisher.takePublishedJobs<FaireProductOutOfStockPolicyChangedJob>().single()
        assertThat(job.brandLinkToken).isEqualTo(brandLinkToken)
        assertThat(job.posProductId).isEqualTo(posProductId)
    }

    @Test
    fun `publishes a push when an option is deleted`() {
        onPosProductUpdated(updatedOptionChangeSet(DbPosProductOption::deleted, oldValue = false, newValue = true))

        assertThat(jobPublisher.takePublishedJobs<FaireProductOutOfStockPolicyChangedJob>()).hasSize(1)
    }

    @Test
    fun `publishes a push when an option is added`() {
        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosProductOption>>()
        collectionChangeSet.trackAddedItem(optionId)

        onPosProductUpdated(collectionChangeSet.toChangeSet(DbPosProduct::options))

        assertThat(jobPublisher.takePublishedJobs<FaireProductOutOfStockPolicyChangedJob>()).hasSize(1)
    }

    @Test
    fun `does not publish when an unrelated option field changes`() {
        onPosProductUpdated(updatedOptionChangeSet(DbPosProductOption::name, oldValue = "Old", newValue = "New"))

        assertThat(jobPublisher.takePublishedJobs<FaireProductOutOfStockPolicyChangedJob>()).isEmpty()
    }

    @Test
    fun `does not publish when the brand has not opted in`() {
        every { mockBrandLink.outOfStockPolicySync } returns false

        onPosProductUpdated(updatedOptionChangeSet(DbPosProductOption::sellsWhenOutOfStock, oldValue = false, newValue = true))

        assertThat(jobPublisher.takePublishedJobs<FaireProductOutOfStockPolicyChangedJob>()).isEmpty()
    }

    @Test
    fun `does not publish when the rollout flag is off`() {
        every { settings.get(brandToken, ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918) } returns false

        onPosProductUpdated(updatedOptionChangeSet(DbPosProductOption::sellsWhenOutOfStock, oldValue = false, newValue = true))

        assertThat(jobPublisher.takePublishedJobs<FaireProductOutOfStockPolicyChangedJob>()).isEmpty()
    }

    private fun onPosProductUpdated(changeSet: ChangeSet) {
        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = changeSet,
        )
    }

    private fun <T> updatedOptionChangeSet(
        property: KProperty<T>,
        oldValue: T,
        newValue: T,
    ): ChangeSet {
        val optionChangeSet = MutableChangeSet()
        optionChangeSet += PropertyChange.Scalar(property = property, oldValue = oldValue, newValue = newValue)
        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosProductOption>>()
        collectionChangeSet.trackUpdatedItem(optionId, optionChangeSet)
        return collectionChangeSet.toChangeSet(DbPosProduct::options)
    }
}
