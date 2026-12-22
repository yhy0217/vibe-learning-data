package com.faire.shop_integration.faire.brand.sync.inventory

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.toId
import com.faire.proto.shopify.GetShopifyInventoryLevelsResponse
import com.faire.proto.shopify.ShopifyInventoryLevel
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.client.PaginatingResponse
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.listener.PosProductOptionData
import com.faire.shop_integration.syncpos.listener.PosSyncEventNotifier
import com.faire.shop_integration.syncpos.shopify.ShopifyInventoryLevelUpdater
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullForPosOptionsJob
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullForPosOptionsJobHandler
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class ShopifyInventoryLevelPullForPosOptionsJobHandlerTest {
    private val transactor = mockk<Transactor>()
    private val shopifyClient = mockk<ShopifyClient>()
    private val shopifyInventoryLevelUpdater = mockk<ShopifyInventoryLevelUpdater>()
    private val posSyncEventNotifier = mockk<PosSyncEventNotifier>()
    private val session = mockk<ReadSession>()

    private val handler = ShopifyInventoryLevelPullForPosOptionsJobHandler(
        transactor = transactor,
        shopifyClient = shopifyClient,
        shopifyInventoryLevelUpdater = shopifyInventoryLevelUpdater,
        posSyncEventNotifier = posSyncEventNotifier,
        inventoryItemChunkSize = 50,
    )

    private val posLinkToken = "rposl_123".toToken<RETAILER_POS_LINK>()

    private var updatedInventoryLevels: List<ShopifyInventoryLevel>? = null
    private var firedInventoryCountUpdatedFor: Pair<Token<RETAILER_POS_LINK>, Set<PosProductOptionData>>? = null

    init {
        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            val block = firstArg<(ReadSession) -> Any>()
            block(session)
        }
        every { shopifyInventoryLevelUpdater.updateInventoryLevels(inventoryLevels = any()) } answers {
            updatedInventoryLevels = firstArg()
            Instant.parse("2024-01-01T00:00:00Z")
        }
        every { posSyncEventNotifier.fireInventoryCountUpdated(any(), any()) } answers {
            firedInventoryCountUpdatedFor = firstArg<Token<RETAILER_POS_LINK>>() to secondArg()
        }
    }

    @Test
    fun `pulls live inventory levels and fires the inventory-count-updated event`() {
        val optionId1 = 1.toId<DbPosProductOption>()
        val optionId2 = 2.toId<DbPosProductOption>()
        every { session.load(DbPosProductOption::class.java, optionId1) } returns
            mockk<DbPosProductOption>(relaxed = true) {
                every { id } returns optionId1
                every { shopify_inventory_item_external_id } returns "111"
                every { external_id } returns "e1"
                every { sku } returns "sku-1"
            }
        every { session.load(DbPosProductOption::class.java, optionId2) } returns
            mockk<DbPosProductOption>(relaxed = true) {
                every { id } returns optionId2
                every { shopify_inventory_item_external_id } returns "222"
                every { external_id } returns "e2"
                every { sku } returns "sku-2"
            }

        val inventoryLevels = listOf(
            buildInventoryLevel(inventoryItemId = 111L, available = 5L),
            buildInventoryLevel(inventoryItemId = 222L, available = 7L),
        )
        every {
            shopifyClient.getInventoryLevels(
                previousResponse = null,
                inventoryItemIds = listOf(111L, 222L),
            )
        } returns PaginatingResponse(
            response = GetShopifyInventoryLevelsResponse(inventoryLevels = inventoryLevels),
            nextPage = null,
            previousPage = null,
        )

        val job = ShopifyInventoryLevelPullForPosOptionsJob(
            identifierToken = posLinkToken,
            posProductOptionIds = listOf(optionId1, optionId2),
        )

        val jobRun = handler.handleInTokenScope(job)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(updatedInventoryLevels).isEqualTo(inventoryLevels)
        assertThat(firedInventoryCountUpdatedFor?.first).isEqualTo(posLinkToken)
        assertThat(firedInventoryCountUpdatedFor?.second).containsExactlyInAnyOrder(
            PosProductOptionData(id = optionId1, externalId = "e1", oldSku = "sku-1", newSku = "sku-1"),
            PosProductOptionData(id = optionId2, externalId = "e2", oldSku = "sku-2", newSku = "sku-2"),
        )
    }

    @Test
    fun `does nothing when none of the given options have a Shopify inventory item id`() {
        val optionId = 1.toId<DbPosProductOption>()
        every { session.load(DbPosProductOption::class.java, optionId) } returns
            mockk<DbPosProductOption>(relaxed = true) {
                every { id } returns optionId
                every { shopify_inventory_item_external_id } returns null
                every { external_id } returns "e1"
                every { sku } returns "sku-1"
            }

        val job = ShopifyInventoryLevelPullForPosOptionsJob(
            identifierToken = posLinkToken,
            posProductOptionIds = listOf(optionId),
        )

        val jobRun = handler.handleInTokenScope(job)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(updatedInventoryLevels).isNull()
        assertThat(firedInventoryCountUpdatedFor).isNull()
    }

    @Test
    fun `completes without pushing anything when the Shopify API call fails`() {
        val optionId = 1.toId<DbPosProductOption>()
        every { session.load(DbPosProductOption::class.java, optionId) } returns
            mockk<DbPosProductOption>(relaxed = true) {
                every { id } returns optionId
                every { shopify_inventory_item_external_id } returns "111"
                every { external_id } returns "e1"
                every { sku } returns "sku-1"
            }
        every {
            shopifyClient.getInventoryLevels(previousResponse = null, inventoryItemIds = listOf(111L))
        } throws ApiFailureException(ApiFailure(reason = ApiFailureReason.NETWORK_ERROR))

        val job = ShopifyInventoryLevelPullForPosOptionsJob(
            identifierToken = posLinkToken,
            posProductOptionIds = listOf(optionId),
        )

        val jobRun = handler.handleInTokenScope(job)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(updatedInventoryLevels).isNull()
        assertThat(firedInventoryCountUpdatedFor).isNull()
    }

    @Test
    fun `does not fire the event when Shopify returns levels but persisting them fails`() {
        val optionId = 1.toId<DbPosProductOption>()
        every { session.load(DbPosProductOption::class.java, optionId) } returns
            mockk<DbPosProductOption>(relaxed = true) {
                every { id } returns optionId
                every { shopify_inventory_item_external_id } returns "111"
                every { external_id } returns "e1"
                every { sku } returns "sku-1"
            }
        every {
            shopifyClient.getInventoryLevels(previousResponse = null, inventoryItemIds = listOf(111L))
        } returns PaginatingResponse(
            response = GetShopifyInventoryLevelsResponse(inventoryLevels = listOf(buildInventoryLevel(111L, 5L))),
            nextPage = null,
            previousPage = null,
        )
        // updateInventoryLevels returns null when every batch it tried to persist failed.
        every { shopifyInventoryLevelUpdater.updateInventoryLevels(inventoryLevels = any()) } returns null

        val job = ShopifyInventoryLevelPullForPosOptionsJob(
            identifierToken = posLinkToken,
            posProductOptionIds = listOf(optionId),
        )

        val jobRun = handler.handleInTokenScope(job)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(firedInventoryCountUpdatedFor).isNull()
    }

    private fun buildInventoryLevel(inventoryItemId: Long, available: Long): ShopifyInventoryLevel {
        return ShopifyInventoryLevel(
            available = available,
            inventoryItemId = inventoryItemId,
            locationId = 1L,
            updatedAt = "2024-01-01T00:00:00Z",
        )
    }
}
