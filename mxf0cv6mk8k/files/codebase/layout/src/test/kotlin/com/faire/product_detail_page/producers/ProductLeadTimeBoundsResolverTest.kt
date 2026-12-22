package com.faire.product_detail_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_detail_page.producers.ProductLeadTimeBoundsResolver.EffectiveLeadTime
import com.faire.proto.data.Brand
import com.faire.proto.data.ProductLeadTimeConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductLeadTimeBoundsResolverTest {
    @ParameterizedTest
    @CsvSource(
        nullValues = ["null"],
        value = [
            "3, 7, 5, null, null, 3, 7, 5",
            "3, 7, 5, 10, 14, 10, 14, 14",
            "3, null, 5, 10, null, 10, null, 5",
            "null, null, null, null, null, null, null, null",
        ],
    )
    fun `resolves the effective lead time from the brand bounds and the product override`(
        brandLowerBoundLeadTimeDays: Long?,
        brandUpperBoundLeadTimeDays: Long?,
        brandLeadTimeDays: Long?,
        overrideLowerBoundLeadTimeDays: Long?,
        overrideUpperBoundLeadTimeDays: Long?,
        expectedLowerBoundLeadTimeDays: Long?,
        expectedUpperBoundLeadTimeDays: Long?,
        expectedLeadTimeDays: Long?,
    ) {
        val productLeadTimeConfig = ProductLeadTimeConfig(
            lowerBoundLeadTimeDays = overrideLowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = overrideUpperBoundLeadTimeDays,
        ).takeIf { overrideLowerBoundLeadTimeDays != null || overrideUpperBoundLeadTimeDays != null }

        val effectiveLeadTime = ProductLeadTimeBoundsResolver.resolveEffectiveLeadTime(
            brandLowerBoundLeadTimeDays = brandLowerBoundLeadTimeDays,
            brandUpperBoundLeadTimeDays = brandUpperBoundLeadTimeDays,
            brandLeadTimeDays = brandLeadTimeDays,
            productLeadTimeConfig = productLeadTimeConfig,
        )

        assertThat(effectiveLeadTime).isEqualTo(
            EffectiveLeadTime(
                lowerBoundLeadTimeDays = expectedLowerBoundLeadTimeDays,
                upperBoundLeadTimeDays = expectedUpperBoundLeadTimeDays,
                leadTimeDays = expectedLeadTimeDays,
            ),
        )
    }

    @Test
    fun `reads the lead time fields off the brand`() {
        val effectiveLeadTime = ProductLeadTimeBoundsResolver.resolveEffectiveLeadTime(
            brand = Brand(lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 7L, leadTimeDays = 5L),
            productLeadTimeConfig = null,
        )

        assertThat(effectiveLeadTime).isEqualTo(
            EffectiveLeadTime(lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 7L, leadTimeDays = 5L),
        )
    }
}
