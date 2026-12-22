package com.faire.shop_integration.faire.brand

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
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619
import com.faire.shop_integration.faire.brand.DbFaireBrand
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullForPosOptionsJob
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class BrandTrackInventoryChangedPosSyncEventListenerTest {
    private val transactor = mockk<Transactor>(relaxed = true)
    private val jobPublisher = NoopJobPublisher()
    private val posLinkScoping = mockk<PosLinkScoping>(relaxed = true)
    private val settings = mockk<Settings>(relaxed = true)
    private val session = mockk<ReadSession>()

    private val listener = BrandTrackInventoryChangedPosSyncEventListener(
        transactor = transactor,
        jobPublisher = jobPublisher,
        posLinkScoping = posLinkScoping,
        settings = settings,
    )

    private val posLinkToken = "rposl_123".toToken<RETAILER_POS_LINK>()
    private val brandLinkToken = "rposbl_123".toToken<RETAILER_POS_BRAND_LINK>()
    private val brandToken = "b_123".toToken<BRAND>()

    private val brandLinkId = 999.toId<DbBrandLink>()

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
        val mockBrandLink = mockk<DbBrandLink>(relaxed = true) {
            every { id } returns brandLinkId
            every { token } returns brandLinkToken
            every { faire_brand } returns mockFaireBrand
        }
        every { BrandLinkQueries.findActiveByPosLinkToken(any(), any()) } returns mockBrandLink

        every { settings.get(brandToken, ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619) } returns true
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandLinkQueries)
    }

    @Test
    fun `should publish inventory push when an option becomes untracked (true to false)`() {
        val optionId = 123.toId<DbPosProductOption>()
        val posProductId = 456.toId<DbPosProduct>()

        val changeSet = createOptionsChangeSetWithTrackInventoryChange(optionId, oldValue = true, newValue = false)

        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = changeSet,
        )

        val publishedJobs = jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()
        assertThat(publishedJobs).hasSize(1)

        val job = publishedJobs.single()
        assertThat(job.identifierToken).isEqualTo(brandLinkToken)
        assertThat(job.posProductOptionIds).containsExactly(optionId)
        assertThat(job.triggeredBy).isEqualTo(FaireInventoryUpdater.InventoryPushType.INVENTORY_UPDATE_EVENT_FOR_SINGLE_PRODUCT_OPTION)
    }

    @Test
    fun `should publish a live inventory pull when an option becomes tracked (false to true)`() {
        val optionId = 123.toId<DbPosProductOption>()
        val posProductId = 456.toId<DbPosProduct>()

        val changeSet = createOptionsChangeSetWithTrackInventoryChange(optionId, oldValue = false, newValue = true)

        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = changeSet,
        )

        assertThat(jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).isEmpty()

        val publishedJobs = jobPublisher.takePublishedJobs<ShopifyInventoryLevelPullForPosOptionsJob>()
        assertThat(publishedJobs).hasSize(1)

        val job = publishedJobs.single()
        assertThat(job.identifierToken).isEqualTo(posLinkToken)
        assertThat(job.posProductOptionIds).containsExactly(optionId)
    }

    @Test
    fun `should not publish anything for a null to true initial establishment`() {
        val optionId = 123.toId<DbPosProductOption>()
        val posProductId = 456.toId<DbPosProduct>()

        val changeSet = createOptionsChangeSetWithTrackInventoryChange(optionId, oldValue = null, newValue = true)

        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = changeSet,
        )

        assertThat(jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<ShopifyInventoryLevelPullForPosOptionsJob>()).isEmpty()
    }

    @Test
    fun `should publish separate jobs for options changing track_inventory in opposite directions`() {
        val newlyTrackedOptionId = 123.toId<DbPosProductOption>()
        val newlyUntrackedOptionId = 456.toId<DbPosProductOption>()
        val posProductId = 789.toId<DbPosProduct>()

        val changeSet = createOptionsChangeSetWithTrackInventoryChanges(
            listOf(
                Triple(newlyTrackedOptionId, false, true),
                Triple(newlyUntrackedOptionId, true, false),
            ),
        )

        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = changeSet,
        )

        val untrackedPushJobs = jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()
        assertThat(untrackedPushJobs).hasSize(1)
        assertThat(untrackedPushJobs.single().posProductOptionIds).containsExactly(newlyUntrackedOptionId)

        val trackedPullJobs = jobPublisher.takePublishedJobs<ShopifyInventoryLevelPullForPosOptionsJob>()
        assertThat(trackedPullJobs).hasSize(1)
        assertThat(trackedPullJobs.single().posProductOptionIds).containsExactly(newlyTrackedOptionId)
    }

    @Test
    fun `should publish inventory push when multiple options have track_inventory changes`() {
        val optionId1 = 123.toId<DbPosProductOption>()
        val optionId2 = 456.toId<DbPosProductOption>()
        val posProductId = 789.toId<DbPosProduct>()

        val changeSet = createOptionsChangeSetWithMultipleTrackInventoryChanges(
            listOf(optionId1, optionId2),
        )

        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = changeSet,
        )

        val publishedJobs = jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()
        assertThat(publishedJobs).hasSize(1)

        val job = publishedJobs.single()
        assertThat(job.identifierToken).isEqualTo(brandLinkToken)
        assertThat(job.posProductOptionIds).containsExactlyInAnyOrder(optionId1, optionId2)
    }

    @Test
    fun `should not publish inventory push for newly added options that are not yet matched`() {
        val newOptionId = 123.toId<DbPosProductOption>()
        val posProductId = 456.toId<DbPosProduct>()

        val changeSet = createOptionsChangeSetWithAddedOption(newOptionId)

        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = changeSet,
        )

        assertNoJobsPublished()
    }

    @Test
    fun `should not publish inventory push when options change but track_inventory does not`() {
        val optionId = 123.toId<DbPosProductOption>()
        val posProductId = 456.toId<DbPosProduct>()

        val changeSet = createOptionsChangeSetWithoutTrackInventoryChange(optionId)

        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = changeSet,
        )

        assertNoJobsPublished()
    }

    @Test
    fun `should not publish inventory push when no options changes exist`() {
        val posProductId = 456.toId<DbPosProduct>()

        val changeSet = ChangeSet.EMPTY

        listener.onPosProductUpdated(
            posLinkToken = posLinkToken,
            posProductId = posProductId,
            posProductChangeSet = changeSet,
        )

        assertNoJobsPublished()
    }

    private fun assertNoJobsPublished() {
        assertThat(jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<ShopifyInventoryLevelPullForPosOptionsJob>()).isEmpty()
    }

    private fun createOptionsChangeSetWithTrackInventoryChange(
        optionId: Id<DbPosProductOption>,
        oldValue: Boolean?,
        newValue: Boolean?,
    ): ChangeSet {
        return createOptionsChangeSetWithTrackInventoryChanges(listOf(Triple(optionId, oldValue, newValue)))
    }

    private fun createOptionsChangeSetWithTrackInventoryChanges(
        changes: List<Triple<Id<DbPosProductOption>, Boolean?, Boolean?>>,
    ): ChangeSet {
        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosProductOption>>()

        for ((optionId, oldValue, newValue) in changes) {
            val optionChangeSet = MutableChangeSet()
            optionChangeSet += PropertyChange.Scalar(
                property = DbPosProductOption::track_inventory,
                oldValue = oldValue,
                newValue = newValue,
            )
            collectionChangeSet.trackUpdatedItem(optionId, optionChangeSet)
        }

        return collectionChangeSet.toChangeSet(DbPosProduct::options)
    }

    private fun createOptionsChangeSetWithMultipleTrackInventoryChanges(
        optionIds: List<Id<DbPosProductOption>>,
    ): ChangeSet {
        return createOptionsChangeSetWithTrackInventoryChanges(
            optionIds.map { Triple(it, true, false) },
        )
    }

    private fun createOptionsChangeSetWithAddedOption(
        optionId: Id<DbPosProductOption>,
    ): ChangeSet {
        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosProductOption>>()
        collectionChangeSet.trackAddedItem(optionId)
        return collectionChangeSet.toChangeSet(DbPosProduct::options)
    }

    private fun createOptionsChangeSetWithoutTrackInventoryChange(
        optionId: Id<DbPosProductOption>,
    ): ChangeSet {
        val optionChangeSet = MutableChangeSet()
        optionChangeSet += PropertyChange.Scalar(
            property = DbPosProductOption::name,
            oldValue = "Old Name",
            newValue = "New Name",
        )

        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosProductOption>>()
        collectionChangeSet.trackUpdatedItem(optionId, optionChangeSet)

        return collectionChangeSet.toChangeSet(DbPosProduct::options)
    }
}
