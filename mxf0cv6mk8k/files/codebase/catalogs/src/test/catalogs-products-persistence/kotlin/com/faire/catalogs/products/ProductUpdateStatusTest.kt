package com.faire.catalogs.products

import com.faire.catalogs.products.entities.ProductOptionUpdateStatus
import com.faire.catalogs.products.entities.ProductOptionUpdateStatuses
import com.faire.catalogs.products.entities.ProductUpdateStatus
import com.faire.catalogs.products.entities.ProductUpdateStatus.Companion.OnlyProductUpdates
import com.faire.catalogs.products.entities.ProductUpdateStatus.HasUpdates
import com.faire.catalogs.products.entities.ProductUpdateStatus.NoUpdates
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class ProductUpdateStatusTest {
    @Test
    fun `from returns correct values`() {
        assertThat(ProductUpdateStatus.from(hasProductUpdates = true))
            .isEqualTo(HasUpdates(hasProductUpdates = true, productOptionUpdates = ProductOptionUpdateStatuses.EMPTY))

        val optionToken = "po_abcd".toToken<PRODUCT_OPTION>()
        val nonEmptyOptionStatuses =
            ProductOptionUpdateStatuses.from(optionToken to ProductOptionUpdateStatus.HasUpdates)

        assertThat(ProductUpdateStatus.from(productOptionUpdates = nonEmptyOptionStatuses))
            .isEqualTo(HasUpdates(hasProductUpdates = false, productOptionUpdates = nonEmptyOptionStatuses))

        assertThat(ProductUpdateStatus.from(hasProductUpdates = true, productOptionUpdates = nonEmptyOptionStatuses))
            .isEqualTo(HasUpdates(hasProductUpdates = true, productOptionUpdates = nonEmptyOptionStatuses))
    }

    @Test
    fun `HasUpdates merge is symmetric`() {
        val optionToken1 = "po_1".toToken<PRODUCT_OPTION>()
        val optionsUpdate1 = ProductOptionUpdateStatuses.from(optionToken1 to ProductOptionUpdateStatus.HasUpdates)

        val update1 = ProductUpdateStatus.from(productOptionUpdates = optionsUpdate1)

        val optionToken2 = "po_2".toToken<PRODUCT_OPTION>()
        val optionsUpdate2 = ProductOptionUpdateStatuses.from(optionToken2 to ProductOptionUpdateStatus.HasUpdates)

        val update2 = ProductUpdateStatus.from(productOptionUpdates = optionsUpdate2)

        val expectedMerge = ProductUpdateStatus.from(
            productOptionUpdates = ProductOptionUpdateStatuses.from(
                optionToken1 to ProductOptionUpdateStatus.HasUpdates,
                optionToken2 to ProductOptionUpdateStatus.HasUpdates,
            ),
        )

        assertThat(update1 + update2)
            .isEqualTo(expectedMerge)
        assertThat(update2 + update1)
            .isEqualTo(expectedMerge)
    }

    @Test
    fun `NoUpdates merge always returns right`() {
        val optionToken = "po_1".toToken<PRODUCT_OPTION>()
        val optionsUpdate = ProductOptionUpdateStatuses.from(optionToken to ProductOptionUpdateStatus.HasUpdates)

        val inputs = listOf(
            OnlyProductUpdates,
            ProductUpdateStatus.from(productOptionUpdates = optionsUpdate),
            NoUpdates,
        )

        assertThat(inputs).allSatisfy { right ->
            assertThat(NoUpdates + right)
                .isEqualTo(right)
        }
    }
}
