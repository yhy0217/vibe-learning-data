package com.faire.products.inventory

import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.FulfilledByFaireOpenOrderMigrationResolver.OpenOrderItem
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfilledByFaireOpenOrderMigrationResolverTest {
    private val brandOrderToken: Token<BRAND_ORDER> = "bo_first".toToken()
    private val firstProductToken: Token<PRODUCT> = "p_first".toToken()
    private val secondProductToken: Token<PRODUCT> = "p_second".toToken()
    private val firstOptionToken: Token<PRODUCT_OPTION> = "po_first".toToken()
    private val secondOptionToken: Token<PRODUCT_OPTION> = "po_second".toToken()
    private val thirdOptionToken: Token<PRODUCT_OPTION> = "po_third".toToken()
    private val faireLocationToken: Token<INVENTORY_LOCATION> = "il_faire".toToken()
    private val brandLocationToken: Token<INVENTORY_LOCATION> = "il_brand".toToken()

    @Test
    fun `committed units are summed per option and grouped by product`() {
        val unitsByProduct = FulfilledByFaireOpenOrderMigrationResolver.committedUnitsByProduct(
            listOf(
                OpenOrderItem(productToken = firstProductToken, productOptionToken = firstOptionToken, quantity = 2),
                OpenOrderItem(productToken = firstProductToken, productOptionToken = firstOptionToken, quantity = 3),
                OpenOrderItem(productToken = firstProductToken, productOptionToken = secondOptionToken, quantity = 4),
                OpenOrderItem(productToken = secondProductToken, productOptionToken = thirdOptionToken, quantity = 1),
            ),
        )

        assertThat(unitsByProduct).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                firstProductToken to mapOf(firstOptionToken to 5L, secondOptionToken to 4L),
                secondProductToken to mapOf(thirdOptionToken to 1L),
            ),
        )
    }

    @Test
    fun `no items means no committed units`() {
        assertThat(FulfilledByFaireOpenOrderMigrationResolver.committedUnitsByProduct(listOf())).isEmpty()
    }

    @Test
    fun `committed move adjustments add the units at the destination and remove them at the source`() {
        val adjustments = FulfilledByFaireOpenOrderMigrationResolver.committedMoveAdjustments(
            unitsByOptionToken = mapOf(firstOptionToken to 5L, secondOptionToken to 3L),
            fromLocationToken = brandLocationToken,
            toLocationToken = faireLocationToken,
        )

        assertThat(adjustments).containsExactlyInAnyOrder(
            committedAdjustment(firstOptionToken, units = 5L, inventoryLocationToken = faireLocationToken),
            committedAdjustment(firstOptionToken, units = -5L, inventoryLocationToken = brandLocationToken),
            committedAdjustment(secondOptionToken, units = 3L, inventoryLocationToken = faireLocationToken),
            committedAdjustment(secondOptionToken, units = -3L, inventoryLocationToken = brandLocationToken),
        )
    }

    @Test
    fun `idempotence token is stable per order, product and location and differs between locations`() {
        val faireToken = FulfilledByFaireOpenOrderMigrationResolver.idempotenceToken(
            brandOrderToken = brandOrderToken,
            productToken = firstProductToken,
            toLocationToken = faireLocationToken,
        )

        assertThat(faireToken).isEqualTo(
            "FulfilledByFaireMultiLocationOpenOrderMigration|bo_first|p_first|il_faire",
        )
        assertThat(
            FulfilledByFaireOpenOrderMigrationResolver.idempotenceToken(
                brandOrderToken = brandOrderToken,
                productToken = firstProductToken,
                toLocationToken = brandLocationToken,
            ),
        ).isNotEqualTo(faireToken)
    }

    private fun committedAdjustment(
        productOptionToken: Token<PRODUCT_OPTION>,
        units: Long,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ) = InventoryServiceClient.OptionAdjustment(
        productOptionToken = productOptionToken,
        onHandAdjustment = null,
        committedAdjustment = InventoryAdjustment.Adjustment(units),
        inventoryLocationToken = inventoryLocationToken,
    )
}
