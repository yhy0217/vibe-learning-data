package com.faire.catalogs.products

import com.faire.common.ReducedTaxRate
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.retailers.internal_service.ReducedTaxRate as ProtoReducedTaxRate

@TagProductArea(ProductArea.TAXES)
internal class ReducedTaxRateProtoParityTest {
    @Test
    fun `every reduced tax rate except the misconfigured SVK_5_VAT has a proto counterpart`() {
        val protoNames = ProtoReducedTaxRate.entries.mapToSet { it.name }

        val missingFromProto = ReducedTaxRate.entries.filter { it.name !in protoNames }

        assertThat(missingFromProto).containsExactly(ReducedTaxRate.SVK_5_VAT)
    }
}
