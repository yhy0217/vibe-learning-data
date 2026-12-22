package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.ProductOptionTestersRules
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.xlsx.columns.EditablePriceColumn.Companion.BLANK
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductOptionTestersRulesTest {
    @Test
    fun `missing tester prices preserve existing testers`() {
        assertThat(
            ProductOptionTestersRules.hasTesters(
                testerPrice = null,
                canadianTesterPrice = null,
                ukTesterPrice = null,
                euTesterPrice = null,
                australianTesterPrice = null,
                mexicanTesterPrice = null,
                existingHasTesters = true,
            ),
        ).isTrue()
    }

    @Test
    fun `blank tester prices disable testers`() {
        assertThat(
            ProductOptionTestersRules.hasTesters(
                testerPrice = BLANK,
                canadianTesterPrice = null,
                ukTesterPrice = null,
                euTesterPrice = null,
                australianTesterPrice = null,
                mexicanTesterPrice = null,
                existingHasTesters = true,
            ),
        ).isFalse()
    }

    @Test
    fun `a set tester price enables testers`() {
        assertThat(
            ProductOptionTestersRules.hasTesters(
                testerPrice = FaireMoney(amountCents = 233L, currency = "USD"),
                canadianTesterPrice = null,
                ukTesterPrice = null,
                euTesterPrice = null,
                australianTesterPrice = null,
                mexicanTesterPrice = null,
                existingHasTesters = false,
            ),
        ).isTrue()
    }

    @Test
    fun `a set Mexican tester price enables testers`() {
        assertThat(
            ProductOptionTestersRules.hasTesters(
                testerPrice = null,
                canadianTesterPrice = null,
                ukTesterPrice = null,
                euTesterPrice = null,
                australianTesterPrice = null,
                mexicanTesterPrice = FaireMoney(amountCents = 233L, currency = "MXN"),
                existingHasTesters = false,
            ),
        ).isTrue()
    }

    @Test
    fun `changing testers on a subset of options requires every option in the sheet`() {
        val existing = listOf(option("S", hasTesters = true), option("M", hasTesters = true))
        val updatedSubset = listOf(option("S", hasTesters = false))

        assertThat(ProductOptionTestersRules.mixedTesterStateErrorKey(existing, updatedSubset))
            .isEqualTo("xlsx_bulk_uploader.error.must_include_all_options_for_testers")
    }

    @Test
    fun `changing testers on every option is allowed`() {
        val existing = listOf(option("S", hasTesters = true), option("M", hasTesters = true))
        val updated = listOf(option("S", hasTesters = false), option("M", hasTesters = false))

        assertThat(ProductOptionTestersRules.mixedTesterStateErrorKey(existing, updated)).isNull()
    }

    @Test
    fun `soft deleted options are ignored when checking tester state`() {
        val existing = listOf(
            option("S", hasTesters = true),
            option("M", hasTesters = false, lifecycleState = SOFT_DELETED),
        )
        val updated = listOf(option("S", hasTesters = true))

        assertThat(ProductOptionTestersRules.mixedTesterStateErrorKey(existing, updated)).isNull()
    }

    private fun option(
        value: String,
        hasTesters: Boolean,
        lifecycleState: LifecycleState = PUBLISHED,
    ): ProductOption {
        return ProductOption(
            lifecycleState = lifecycleState,
            hasTesters = hasTesters,
            variations = listOf(ProductVariation(name = "Size", value_ = value)),
        )
    }
}
