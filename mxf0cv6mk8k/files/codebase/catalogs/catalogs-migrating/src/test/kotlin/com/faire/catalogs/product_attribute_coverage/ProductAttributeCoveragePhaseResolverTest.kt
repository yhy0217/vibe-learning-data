package com.faire.catalogs.product_attribute_coverage

import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseResolver.COVERAGE_THRESHOLD
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.ProductAttributeCoveragePhase
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_PLUS)
internal class ProductAttributeCoveragePhaseResolverTest {

    @Test
    fun `returns COMPLETE when brand has no products`() {
        val result = ProductAttributeCoveragePhaseResolver.resolve(
            totalNumOfActiveProductOptions = 0,
            numOfActiveProductOptionsMissingGtin = 1,
            numOfActiveProductOptionsMissingKeyAttributes = 1,
        )
        assertThat(result.phase).isEqualTo(ProductAttributeCoveragePhase.COMPLETE)
        assertThat(result.numOfActiveProductOptionsMissingKeyAttributes).isNull()
    }

    @Test
    fun `returns MISSING_GTIN when brand has products missing GTIN above threshold`() {
        val result = ProductAttributeCoveragePhaseResolver.resolve(
            totalNumOfActiveProductOptions = 10,
            numOfActiveProductOptionsMissingGtin = 10,
            numOfActiveProductOptionsMissingKeyAttributes = 0,
        )
        assertThat(result.phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
        assertThat(result.numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(10L)
    }

    @Test
    fun `returns MISSING_KEY_ATTRIBUTES when GTIN is filled but key attributes missing`() {
        val result = ProductAttributeCoveragePhaseResolver.resolve(
            totalNumOfActiveProductOptions = 10,
            numOfActiveProductOptionsMissingGtin = 0,
            numOfActiveProductOptionsMissingKeyAttributes = 10,
        )
        assertThat(result.phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES)
        assertThat(result.numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(10L)
    }

    @Test
    fun `returns COMPLETE when all attributes are filled`() {
        val result = ProductAttributeCoveragePhaseResolver.resolve(
            totalNumOfActiveProductOptions = 10,
            numOfActiveProductOptionsMissingGtin = 0,
            numOfActiveProductOptionsMissingKeyAttributes = 0,
        )
        assertThat(result.phase).isEqualTo(ProductAttributeCoveragePhase.COMPLETE)
        assertThat(result.numOfActiveProductOptionsMissingKeyAttributes).isNull()
    }

    @Test
    fun `returns MISSING_GTIN when exactly at threshold`() {
        val numMissingGtin = (COVERAGE_THRESHOLD * 100).toLong()
        val total = 100L
        val result = ProductAttributeCoveragePhaseResolver.resolve(
            totalNumOfActiveProductOptions = total,
            numOfActiveProductOptionsMissingGtin = numMissingGtin,
            numOfActiveProductOptionsMissingKeyAttributes = 0,
        )
        assertThat(result.phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
        assertThat(result.numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(numMissingGtin)
    }

    @Test
    fun `returns MISSING_KEY_ATTRIBUTES when GTIN is below threshold`() {
        val numMissingGtin = (COVERAGE_THRESHOLD * 100).toLong() - 1
        val total = 100L
        val result = ProductAttributeCoveragePhaseResolver.resolve(
            totalNumOfActiveProductOptions = total,
            numOfActiveProductOptionsMissingGtin = numMissingGtin,
            numOfActiveProductOptionsMissingKeyAttributes = total,
        )
        assertThat(result.phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES)
        assertThat(result.numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(total)
    }

    @Test
    fun `prioritizes GTIN phase over KEY_ATTRIBUTES when both above threshold`() {
        val result = ProductAttributeCoveragePhaseResolver.resolve(
            totalNumOfActiveProductOptions = 100,
            numOfActiveProductOptionsMissingGtin = 50,
            numOfActiveProductOptionsMissingKeyAttributes = 50,
        )
        assertThat(result.phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
        assertThat(result.numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(50L)
    }
}
