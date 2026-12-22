package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.backfill.InventorySyncOptionsCsvReader.InventorySyncOption.CONTINUE_SELLING_WHEN_OUT_OF_STOCK
import com.faire.shop_integration.backfill.InventorySyncOptionsCsvReader.InventorySyncOption.UNTRACKED_INVENTORY
import com.faire.shop_integration.backfill.InventorySyncOptionsCsvReader.InventorySyncOptionRow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class InventorySyncOptionsCsvReaderTest {

    private val brandToken = Token.generate<BRAND>()

    @ParameterizedTest
    @ValueSource(strings = ["brand_token,option,value", "BRAND_TOKEN,option,value"])
    fun `isHeaderLine identifies the header row`(line: String) {
        assertThat(InventorySyncOptionsCsvReader.isHeaderLine(line)).isTrue()
    }

    @Test
    fun `isHeaderLine returns false for a data row`() {
        assertThat(InventorySyncOptionsCsvReader.isHeaderLine("${brandToken.id},UNTRACKED_INVENTORY,true")).isFalse()
    }

    @Test
    fun `parseRow reads the option and value`() {
        assertThat(InventorySyncOptionsCsvReader.parseRow("${brandToken.id},UNTRACKED_INVENTORY,true"))
            .isEqualTo(InventorySyncOptionRow(brandToken = brandToken, option = UNTRACKED_INVENTORY, value = true))
    }

    @Test
    fun `parseRow trims whitespace and ignores option case`() {
        assertThat(
            InventorySyncOptionsCsvReader.parseRow(" ${brandToken.id} , continue_selling_when_out_of_stock , false "),
        ).isEqualTo(
            InventorySyncOptionRow(brandToken = brandToken, option = CONTINUE_SELLING_WHEN_OUT_OF_STOCK, value = false),
        )
    }

    @Test
    fun `parseRow ignores value case`() {
        assertThat(InventorySyncOptionsCsvReader.parseRow("${brandToken.id},UNTRACKED_INVENTORY,TRUE"))
            .isEqualTo(InventorySyncOptionRow(brandToken = brandToken, option = UNTRACKED_INVENTORY, value = true))
    }

    @Test
    fun `parseRow returns null for invalid rows`() {
        val invalidLines = listOf(
            "   ",
            "not_a_token,UNTRACKED_INVENTORY,true",
            "${brandToken.id},UNTRACKED_INVENTORY",
            "${brandToken.id},UNTRACKED_INVENTORY,true,true",
            "${brandToken.id},UNKNOWN_OPTION,true",
            "${brandToken.id},UNTRACKED_INVENTORY,yes",
            "${brandToken.id},UNTRACKED_INVENTORY,",
        )
        for (line in invalidLines) {
            assertThat(InventorySyncOptionsCsvReader.parseRow(line)).`as`(line).isNull()
        }
    }
}
