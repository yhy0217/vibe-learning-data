package com.faire.shipments.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostDhlAddressSanitizerTest {

    @Test
    fun `sanitizeLine keeps letters digits and spaces only`() {
        assertThat(
            EasyPostDhlAddressSanitizer.sanitizeLine(
                "This name, !@#\$%^&*.,/'is too long for DHLExpress and needs the be shortened",
            ),
        ).isEqualTo("This name is too long for DHLExp")
    }

    @Test
    fun `sanitizeLine truncates to 32 characters`() {
        assertThat(EasyPostDhlAddressSanitizer.NAME_LENGTH_CAP).isEqualTo(32)
        val truncated = checkNotNull(
            EasyPostDhlAddressSanitizer.sanitizeLine(
                "This name is too long for DHLExpress and needs the be shortened",
            ),
        )
        assertThat(truncated).isEqualTo("This name is too long for DHLExp")
        assertThat(truncated).hasSize(32)
    }

    @Test
    fun `sanitizeLine returns null for null input`() {
        assertThat(EasyPostDhlAddressSanitizer.sanitizeLine(null)).isNull()
    }
}
