package com.faire.misk.portkey

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.AUTH)
internal class PortkeyUserClaimsParserTest {
    private val parser = PortkeyUserClaimsParser()

    @ParameterizedTest
    @ValueSource(
        strings = [
            """{"email":"Jane.Doe@Faire.COM"}""",
            """{"email":"Jane.Doe@Faire.COM","sub":"00u1"}""",
            """{"email":"Jane.Doe@Faire.COM","groups":"not-an-array"}""",
            """{"email":"Jane.Doe@Faire.COM","groups":[{"nested":true}]}""",
        ],
    )
    fun `valid faire email is normalized regardless of other claims`(claims: String) {
        val parsed = parser.parseClaims(claims)!!

        assertThat(parsed.email.emailAddress).isEqualTo("jane.doe@faire.com")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "null",
            "not json",
            "[]",
            "\"jane@faire.com\"",
            "{}",
            """{"sub":"jane@faire.com"}""",
            """{"email":null}""",
            """{"email":""}""",
            """{"email":42}""",
            """{"email":["jane@faire.com"]}""",
            """{"email":"jane@notfaire.com"}""",
            """{"email":"jane@notfaire.com","groups":"not-an-array"}""",
            """{"email":"faire.com@evil.com"}""",
            """{"email":"jane@faire.com.evil.com"}""",
            """{"email":"jane@sub.faire.com"}""",
            """{"email":"jane@evil.com@faire.com"}""",
            """{"email":"Jane <jane@faire.com>"}""",
            """{"email":"<jane@faire.com>"}""",
        ],
    )
    fun `claims without a strict faire email are rejected`(claims: String) {
        assertThat(parser.parseClaims(claims)).isNull()
    }

    @Test
    fun `missing claims are rejected`() {
        assertThat(parser.parseClaims(null)).isNull()
    }
}
