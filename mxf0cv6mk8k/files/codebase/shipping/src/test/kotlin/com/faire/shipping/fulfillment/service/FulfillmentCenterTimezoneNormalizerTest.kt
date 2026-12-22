package com.faire.shipping.fulfillment.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentCenterTimezoneNormalizerTest {
    @Test
    fun `passes through iana timezone ids`() {
        assertThat(FulfillmentCenterTimezoneNormalizer.toIanaOrNull("America/Chicago")).isEqualTo("America/Chicago")
    }

    @Test
    fun `maps windows timezone ids to iana`() {
        assertThat(FulfillmentCenterTimezoneNormalizer.toIanaOrNull("Central Standard Time")).isEqualTo("America/Chicago")
    }

    @Test
    fun `omits unknown and blank timezones`() {
        assertThat(FulfillmentCenterTimezoneNormalizer.toIanaOrNull("Not A Timezone")).isNull()
        assertThat(FulfillmentCenterTimezoneNormalizer.toIanaOrNull("  ")).isNull()
        assertThat(FulfillmentCenterTimezoneNormalizer.toIanaOrNull(null)).isNull()
    }
}
