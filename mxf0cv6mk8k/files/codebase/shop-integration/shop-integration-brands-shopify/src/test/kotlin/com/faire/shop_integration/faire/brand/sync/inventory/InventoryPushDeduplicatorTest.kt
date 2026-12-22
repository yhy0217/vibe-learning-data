package com.faire.shop_integration.faire.brand.sync.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.retailers.internal_service.InternalUpdateInventoryLevelsRequest.InternalProductOptionInventory
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030
import com.faire.shop_integration.faire.brand.sync.inventory.InventoryPushDeduplicator.PotentialInventoryPush
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosInventoryPushStateService.PushedOptionInventory
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val QUANTITY = 10L
private const val EXTERNAL_ID = "variant-1"
private val brandToken = Token.generate<BRAND>()
private val posLinkId: Id<DbPosLink> = Id.of(1L)

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class InventoryPushDeduplicatorTest {
    private val settings = mockk<Settings> {
        every { get(brandToken, ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030) } returns true
    }
    private val pushStateStore = FakeInventoryPushStateStore()
    private val deduplicator = InventoryPushDeduplicator(settings, pushStateStore)
    private val pushed = mutableListOf<List<InternalProductOptionInventory>>()

    private val option = Token.generate<PRODUCT_OPTION>()
    private val sourceUpdatedAt = DateTime.parse("2026-11-05T10:00:00.123Z")

    @Test
    fun `a first push is pushed and recorded`() {
        push(skipAlreadyPushed = true)

        assertThat(pushed).containsExactly(listOf(inventoryUpdate(QUANTITY)))
        assertThat(pushStateStore.lastPushes).containsExactlyEntriesOf(
            mapOf(option to PushedOptionInventory(sourceUpdatedAt, QUANTITY)),
        )
    }

    @Test
    fun `the sweep does not push again what the webhook push already delivered`() {
        push(skipAlreadyPushed = true)
        pushed.clear()

        push(skipAlreadyPushed = true)

        assertThat(pushed).containsExactly(listOf())
    }

    @Test
    fun `a newer source update time is pushed`() {
        push(skipAlreadyPushed = true)
        pushed.clear()

        push(skipAlreadyPushed = true, sourceUpdatedAt = sourceUpdatedAt.plusSeconds(1))

        assertThat(pushed).containsExactly(listOf(inventoryUpdate(QUANTITY)))
        assertThat(pushStateStore.lastPushes.getValue(option).sourceUpdatedAt).isEqualTo(sourceUpdatedAt.plusSeconds(1))
    }

    @Test
    fun `the same source update time with a different quantity is pushed`() {
        push(skipAlreadyPushed = true)
        pushed.clear()

        push(skipAlreadyPushed = true, quantity = QUANTITY + 1)

        assertThat(pushed).containsExactly(listOf(inventoryUpdate(QUANTITY + 1)))
    }

    @Test
    fun `a read older than the last push is not pushed and does not change the record`() {
        push(skipAlreadyPushed = true)
        pushed.clear()

        push(skipAlreadyPushed = true, quantity = QUANTITY - 1, sourceUpdatedAt = sourceUpdatedAt.minusSeconds(1))

        assertThat(pushed).containsExactly(listOf())
        assertThat(pushStateStore.lastPushes).containsExactlyEntriesOf(
            mapOf(option to PushedOptionInventory(sourceUpdatedAt, QUANTITY)),
        )
    }

    @Test
    fun `pushes that do not skip are pushed and recorded even when already pushed`() {
        push(skipAlreadyPushed = true)
        pushed.clear()

        push(skipAlreadyPushed = false)

        assertThat(pushed).containsExactly(listOf(inventoryUpdate(QUANTITY)))
        assertThat(pushStateStore.recordCount).isEqualTo(2)
    }

    @Test
    fun `an option without a source update time is always pushed and never recorded`() {
        repeat(2) { push(skipAlreadyPushed = true, sourceUpdatedAt = null) }

        assertThat(pushed).containsExactly(listOf(inventoryUpdate(QUANTITY)), listOf(inventoryUpdate(QUANTITY)))
        assertThat(pushStateStore.lastPushes).isEmpty()
    }

    @Test
    fun `a failed push records nothing`() {
        pushStateStore.sourceUpdatedAtByExternalId[EXTERNAL_ID] = sourceUpdatedAt

        assertThatThrownBy {
            deduplicator.pushIfInventoryUpdated(
                brandToken = brandToken,
                posLinkId = posLinkId,
                potentialPushes = listOf(PotentialInventoryPush(inventoryUpdate(QUANTITY), EXTERNAL_ID)),
                skipAlreadyPushed = true,
                push = { throw IllegalStateException("catalogs unavailable") },
            )
        }.isInstanceOf(IllegalStateException::class.java)

        assertThat(pushStateStore.lastPushes).isEmpty()
    }

    @Test
    fun `a batch pushes and records only the options not already pushed`() {
        push(skipAlreadyPushed = true)
        pushed.clear()
        val newOption = Token.generate<PRODUCT_OPTION>()
        val optionWithoutSourceTime = Token.generate<PRODUCT_OPTION>()
        pushStateStore.sourceUpdatedAtByExternalId["variant-2"] = sourceUpdatedAt

        deduplicator.pushIfInventoryUpdated(
            brandToken = brandToken,
            posLinkId = posLinkId,
            potentialPushes = listOf(
                PotentialInventoryPush(inventoryUpdate(QUANTITY), EXTERNAL_ID),
                PotentialInventoryPush(inventoryUpdate(QUANTITY, newOption), "variant-2"),
                PotentialInventoryPush(inventoryUpdate(QUANTITY, optionWithoutSourceTime), "variant-3"),
            ),
            skipAlreadyPushed = true,
            push = { pushed += it },
        )

        assertThat(pushed).containsExactly(
            listOf(inventoryUpdate(QUANTITY, newOption), inventoryUpdate(QUANTITY, optionWithoutSourceTime)),
        )
        assertThat(pushStateStore.lastPushes).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                option to PushedOptionInventory(sourceUpdatedAt, QUANTITY),
                newOption to PushedOptionInventory(sourceUpdatedAt, QUANTITY),
            ),
        )
    }

    @Test
    fun `with the push marker off everything is pushed and nothing is read or recorded`() {
        push(skipAlreadyPushed = true)
        pushed.clear()
        every { settings.get(brandToken, ENABLE_SHOPIFY_INVENTORY_PUSH_MARKER_261030) } returns false
        val recordCountBefore = pushStateStore.recordCount

        push(skipAlreadyPushed = true)

        assertThat(pushed).containsExactly(listOf(inventoryUpdate(QUANTITY)))
        assertThat(pushStateStore.recordCount).isEqualTo(recordCountBefore)
        assertThat(pushStateStore.readCount).isEqualTo(1)
    }

    private fun push(
        skipAlreadyPushed: Boolean,
        quantity: Long = QUANTITY,
        sourceUpdatedAt: DateTime? = this.sourceUpdatedAt,
    ) {
        pushStateStore.sourceUpdatedAtByExternalId.remove(EXTERNAL_ID)
        if (sourceUpdatedAt != null) {
            pushStateStore.sourceUpdatedAtByExternalId[EXTERNAL_ID] = sourceUpdatedAt
        }
        deduplicator.pushIfInventoryUpdated(
            brandToken = brandToken,
            posLinkId = posLinkId,
            potentialPushes = listOf(PotentialInventoryPush(inventoryUpdate(quantity), EXTERNAL_ID)),
            skipAlreadyPushed = skipAlreadyPushed,
            push = { pushed += it },
        )
    }

    private fun inventoryUpdate(
        quantity: Long,
        productOptionToken: Token<PRODUCT_OPTION> = option,
    ): InternalProductOptionInventory {
        return InternalProductOptionInventory(productOptionToken = productOptionToken.id, quantity = quantity)
    }

    private class FakeInventoryPushStateStore : InventoryPushStateStore {
        val sourceUpdatedAtByExternalId = mutableMapOf<String, DateTime>()
        val lastPushes = mutableMapOf<Token<PRODUCT_OPTION>, PushedOptionInventory>()
        var readCount = 0
        var recordCount = 0

        override fun findSourceUpdatedAt(
            posLinkId: Id<DbPosLink>,
            posProductOptionExternalIds: Collection<String>,
        ): Map<String, DateTime> {
            readCount++
            return sourceUpdatedAtByExternalId.filterKeys { it in posProductOptionExternalIds }
        }

        override fun findLastPushes(
            productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        ): Map<Token<PRODUCT_OPTION>, PushedOptionInventory> {
            return lastPushes.filterKeys { it in productOptionTokens }
        }

        override fun recordPushes(pushedByProductOptionToken: Map<Token<PRODUCT_OPTION>, PushedOptionInventory>) {
            recordCount++
            lastPushes.putAll(pushedByProductOptionToken)
        }
    }
}
