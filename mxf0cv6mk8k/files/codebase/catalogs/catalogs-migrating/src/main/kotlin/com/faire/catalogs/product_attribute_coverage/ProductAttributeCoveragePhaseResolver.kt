package com.faire.catalogs.product_attribute_coverage

import com.faire.proto.product.ProductAttributeCoveragePhase

object ProductAttributeCoveragePhaseResolver {

    const val COVERAGE_THRESHOLD = 0.05

    fun resolve(
        totalNumOfActiveProductOptions: Long,
        numOfActiveProductOptionsMissingGtin: Long,
        numOfActiveProductOptionsMissingKeyAttributes: Long,
    ): ProductAttributeCoverageSummary {
        return when {
            totalNumOfActiveProductOptions == 0L ->
                ProductAttributeCoverageSummary(
                    phase = ProductAttributeCoveragePhase.COMPLETE,
                )
            (numOfActiveProductOptionsMissingGtin.toDouble() / totalNumOfActiveProductOptions) >= COVERAGE_THRESHOLD ->
                ProductAttributeCoverageSummary(
                    phase = ProductAttributeCoveragePhase.MISSING_GTIN,
                    numOfActiveProductOptionsMissingKeyAttributes = numOfActiveProductOptionsMissingGtin,
                )
            (numOfActiveProductOptionsMissingKeyAttributes.toDouble() / totalNumOfActiveProductOptions) >= COVERAGE_THRESHOLD ->
                ProductAttributeCoverageSummary(
                    phase = ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES,
                    numOfActiveProductOptionsMissingKeyAttributes = numOfActiveProductOptionsMissingKeyAttributes,
                )
            else ->
                ProductAttributeCoverageSummary(
                    phase = ProductAttributeCoveragePhase.COMPLETE,
                )
        }
    }
}
