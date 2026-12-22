package com.faire.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.settings.FulfillmentSetting
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryPageJob
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.InventoryItem
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncInventoryJobHandlerTest {
    private val fulfillmentVendorClient = mockk<FulfillmentVendorClient>()
    private val jobPublisher = mockk<JobPublisher>()
    private val settings = mockk<Settings>()
    private val transactor = mockk<Transactor>()
    private val inventorySyncPauseStore = mockk<FulfillmentInventorySyncPauseStore>()

    private lateinit var handler: FulfillmentSyncInventoryJobHandler

    private val brandToken: Token<BRAND> = "b_test_brand".toToken()

    private val publishedJobs = mutableListOf<FulfillmentSyncInventoryPageJob>()

    @BeforeEach
    fun setup() {
        publishedJobs.clear()

        every { transactor.callReplicaReadOnly(any<KReadOnlySessionCall<Boolean>>()) } returns false

        every {
            jobPublisher.publish(any<FulfillmentSyncInventoryPageJob>())
        } answers {
            publishedJobs.add(firstArg())
        }

        every {
            settings.get(any<Token<BRAND>>(), FulfillmentSetting.ENABLE_FBF_SKIP_BUNDLE_INVENTORY_SYNC_260620)
        } returns false

        every { inventorySyncPauseStore.isPaused(any()) } returns false

        handler = FulfillmentSyncInventoryJobHandler(
            fulfillmentVendorClient = fulfillmentVendorClient,
            jobPublisher = jobPublisher,
            settings = settings,
            inventorySyncPauseStore = inventorySyncPauseStore,
            transactor = transactor,
        )
    }

    @Test
    fun `handler skips a paused brand without fetching from the vendor`() {
        every { inventorySyncPauseStore.isPaused(brandToken) } returns true

        val jobRun = handler.handle(FulfillmentSyncInventoryJob(brandToken))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(publishedJobs).isEmpty()
        verify(exactly = 0) { fulfillmentVendorClient.fetchVendorInventory(any(), any(), any()) }
    }

    @Test
    fun `handler publishes multiple page jobs for multiple pages of inventory`() {
        val page1Items = listOf(
            InventoryItem(
                vendorInventoryId = "12345",
                sku = "po_option_1",
                onHandQuantity = 10,
                committedQuantity = 2,
            ),
        )
        val page2Items = listOf(
            InventoryItem(
                vendorInventoryId = "67890",
                sku = "po_option_2",
                onHandQuantity = 5,
                committedQuantity = 1,
            ),
        )

        setupFulfillmentVendorClientMock(listOf(page1Items, page2Items))

        handler.handle(FulfillmentSyncInventoryJob(brandToken))

        assertThat(publishedJobs).hasSize(2)

        with(publishedJobs[0]) {
            assertThat(this.brandToken).isEqualTo(brandToken)
            assertThat(this.vendorInventoryIds).isEqualTo(page1Items.map { it.vendorInventoryId })
            assertThat(this.pageIndex).isEqualTo(0)
        }

        with(publishedJobs[1]) {
            assertThat(this.brandToken).isEqualTo(brandToken)
            assertThat(this.vendorInventoryIds).isEqualTo(page2Items.map { it.vendorInventoryId })
            assertThat(this.pageIndex).isEqualTo(1)
        }
    }

    @Test
    fun `handler does not publish jobs when no inventory items returned`() {
        setupFulfillmentVendorClientMock(listOf())

        handler.handle(FulfillmentSyncInventoryJob(brandToken))

        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `handler skips empty pages from vendor`() {
        val page1Items = listOf(
            InventoryItem(
                vendorInventoryId = "12345",
                sku = "po_option_1",
                onHandQuantity = 10,
                committedQuantity = 2,
            ),
        )
        val emptyPage = listOf<InventoryItem>()
        val page2Items = listOf(
            InventoryItem(
                vendorInventoryId = "67890",
                sku = "po_option_2",
                onHandQuantity = 5,
                committedQuantity = 1,
            ),
        )

        setupFulfillmentVendorClientMock(listOf(page1Items, emptyPage, page2Items))

        handler.handle(FulfillmentSyncInventoryJob(brandToken))

        assertThat(publishedJobs).hasSize(2)
        assertThat(publishedJobs[0].pageIndex).isEqualTo(0)
        assertThat(publishedJobs[1].pageIndex).isEqualTo(1)
    }

    @Test
    fun `handler filters out bundle inventory ids from published page jobs when toggle is enabled`() {
        val bundleItem = InventoryItem(
            vendorInventoryId = "bundle-1",
            sku = "po_bundle",
            onHandQuantity = 0,
            committedQuantity = 0,
        )
        val normalItem = InventoryItem(
            vendorInventoryId = "12345",
            sku = "po_option_1",
            onHandQuantity = 10,
            committedQuantity = 2,
        )

        enableSkipBundlesToggle()
        every { fulfillmentVendorClient.fetchBundleVendorInventoryIds(brandToken) } returns setOf("bundle-1")
        setupFulfillmentVendorClientMock(listOf(listOf(bundleItem, normalItem)))

        handler.handle(FulfillmentSyncInventoryJob(brandToken))

        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(vendorInventoryIds).containsExactly("12345")
            assertThat(inventoryItems).containsExactly(normalItem)
        }
    }

    @Test
    fun `handler does not filter bundles when toggle is disabled`() {
        val bundleItem = InventoryItem(
            vendorInventoryId = "bundle-1",
            sku = "po_bundle",
            onHandQuantity = 0,
            committedQuantity = 0,
        )
        val normalItem = InventoryItem(
            vendorInventoryId = "12345",
            sku = "po_option_1",
            onHandQuantity = 10,
            committedQuantity = 2,
        )

        // Toggle defaults to disabled in setup, so the bundle client is never consulted.
        setupFulfillmentVendorClientMock(listOf(listOf(bundleItem, normalItem)))

        handler.handle(FulfillmentSyncInventoryJob(brandToken))

        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().vendorInventoryIds)
            .containsExactlyInAnyOrder("bundle-1", "12345")
    }

    @Test
    fun `handler falls back to publishing everything when fetching bundle ids fails`() {
        val bundleItem = InventoryItem(
            vendorInventoryId = "bundle-1",
            sku = "po_bundle",
            onHandQuantity = 0,
            committedQuantity = 0,
        )
        val normalItem = InventoryItem(
            vendorInventoryId = "12345",
            sku = "po_option_1",
            onHandQuantity = 10,
            committedQuantity = 2,
        )

        enableSkipBundlesToggle()
        every { fulfillmentVendorClient.fetchBundleVendorInventoryIds(brandToken) } throws RuntimeException("ShipBob down")
        setupFulfillmentVendorClientMock(listOf(listOf(bundleItem, normalItem)))

        handler.handle(FulfillmentSyncInventoryJob(brandToken))

        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().vendorInventoryIds)
            .containsExactlyInAnyOrder("bundle-1", "12345")
    }

    @Test
    fun `handler does not publish or advance page index for a page that is entirely bundles`() {
        val bundleOnlyPage = listOf(
            InventoryItem(
                vendorInventoryId = "bundle-1",
                sku = "po_bundle",
                onHandQuantity = 0,
                committedQuantity = 0,
            ),
        )
        val normalPage = listOf(
            InventoryItem(
                vendorInventoryId = "12345",
                sku = "po_option_1",
                onHandQuantity = 10,
                committedQuantity = 2,
            ),
        )

        enableSkipBundlesToggle()
        every { fulfillmentVendorClient.fetchBundleVendorInventoryIds(brandToken) } returns setOf("bundle-1")
        setupFulfillmentVendorClientMock(listOf(bundleOnlyPage, normalPage))

        handler.handle(FulfillmentSyncInventoryJob(brandToken))

        // Only the normal page is published, and it takes page index 0 since the all-bundle page was skipped.
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(pageIndex).isEqualTo(0)
            assertThat(vendorInventoryIds).containsExactly("12345")
        }
    }

    private fun enableSkipBundlesToggle() {
        every {
            settings.get(brandToken, FulfillmentSetting.ENABLE_FBF_SKIP_BUNDLE_INVENTORY_SYNC_260620)
        } returns true
    }

    private fun setupFulfillmentVendorClientMock(pages: List<List<InventoryItem>>) {
        every {
            fulfillmentVendorClient.fetchVendorInventory(brandToken, any(), any())
        } answers {
            val block = lastArg<(List<InventoryItem>) -> Unit>()
            for (page in pages) {
                block(page)
            }
        }
    }
}
