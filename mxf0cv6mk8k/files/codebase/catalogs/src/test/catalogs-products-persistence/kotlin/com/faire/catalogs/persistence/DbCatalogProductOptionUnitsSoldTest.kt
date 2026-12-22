package com.faire.catalogs.persistence

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class DbCatalogProductOptionUnitsSoldTest {
    @Test
    fun `constructor stores tokens and units sold counts`() {
        val token = Token.generate<PRODUCT_OPTION>()
        val row = DbCatalogProductOptionUnitsSold(
            productOptionToken = token,
            unitsSold7d = 12L,
            unitsSold30d = 99L,
            unitsSold90d = 250L,
        )

        assertThat(row.productOptionToken).isEqualTo(token)
        assertThat(row.unitsSold7d).isEqualTo(12L)
        assertThat(row.unitsSold30d).isEqualTo(99L)
        assertThat(row.unitsSold90d).isEqualTo(250L)
    }
}
