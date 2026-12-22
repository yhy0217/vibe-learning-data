package com.faire.catalogs.persistence

import com.faire.api.isIllegalArgumentException
import com.faire.api.isIllegalStateException
import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class DbProductLeadTimeTest {
    @Test
    fun `constructor requires at least one lead-time bound`() {
        assertThatThrownBy {
            DbProductLeadTime(
                productToken = Token.generate<PRODUCT>(),
                lowerBoundLeadTimeDays = null,
                upperBoundLeadTimeDays = null,
            )
        }.isIllegalArgumentException("At least one lead-time bound must be set")
    }

    @Test
    fun `updateBounds on deleted row throws IllegalStateException`() {
        val dbProductLeadTime = DbProductLeadTime(
            productToken = Token.generate<PRODUCT>(),
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )
        dbProductLeadTime.delete()

        assertThatThrownBy {
            dbProductLeadTime.updateBounds(lowerBoundLeadTimeDays = 5L, upperBoundLeadTimeDays = 10L)
        }.isIllegalStateException("Cannot update bounds on a deleted lead-time row; call undelete() first")
    }

    @Test
    fun `updateBounds after undelete succeeds`() {
        val dbProductLeadTime = DbProductLeadTime(
            productToken = Token.generate<PRODUCT>(),
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )
        dbProductLeadTime.delete()
        dbProductLeadTime.undelete()
        dbProductLeadTime.updateBounds(lowerBoundLeadTimeDays = 5L, upperBoundLeadTimeDays = 10L)

        assertThat(dbProductLeadTime.deleted).isFalse()
        assertThat(dbProductLeadTime.lowerBoundLeadTimeDays).isEqualTo(5L)
        assertThat(dbProductLeadTime.upperBoundLeadTimeDays).isEqualTo(10L)
    }
}
