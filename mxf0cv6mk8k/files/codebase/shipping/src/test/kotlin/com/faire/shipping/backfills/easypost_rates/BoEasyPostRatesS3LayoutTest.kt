package com.faire.shipping.backfills.easypost_rates

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class BoEasyPostRatesS3LayoutTest {
    @Test
    fun `maps model run to sibling input and output prefixes`() {
        assertThat(BoEasyPostRatesS3Layout.inputPrefix("sep26_v1"))
            .isEqualTo("easypost_rates_for_bo_model/sep26_v1/input/")
        assertThat(BoEasyPostRatesS3Layout.outputKey("sep26_v1", "0/data.jsonl"))
            .isEqualTo("easypost_rates_for_bo_model/sep26_v1/output/0/data.jsonl")
    }

    @Test
    fun `rejects an invalid model run`() {
        assertThatThrownBy { BoEasyPostRatesS3Layout.inputPrefix("  /  ") }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("modelRun must contain only")
    }

    @Test
    fun `rejects an unsafe partition name`() {
        assertThatThrownBy { BoEasyPostRatesS3Layout.outputKey("sep26_v1", "../data.jsonl") }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("partitionName must be")
    }
}
