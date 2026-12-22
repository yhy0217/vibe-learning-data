package com.faire.shipping.backfills.ups_dap

import com.faire.api.isIllegalArgumentException
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val STREET1 = "1 Test Way"
private const val STREET2 = "Unit 0"
private const val CITY = "TESTVILLE"
private const val POSTAL_CODE = "00000"
private const val PHONE_NUMBER = "5555550100"

@TagProductArea(ProductArea.SHIPPING)
internal class UpsDapBlacklistFixParserTest {
    private val gson = Gson()
    private val brandToken = Token.generate<BRAND>()
    private val addressToken = Token.generate<ADDRESS>()

    @Test
    fun `parses every field and defaults a missing street2 to empty`() {
        val otherAddressToken = Token.generate<ADDRESS>()
        val json = "[${fixJson(street2 = STREET2)}, ${fixJson(addressToken = otherAddressToken.id, street2 = null)}]"

        val fixes = UpsDapBlacklistFixParser.parse(json)

        assertThat(fixes).containsExactly(
            UpsDapBlacklistFix(
                brandToken = brandToken,
                addressToken = addressToken,
                street1 = STREET1,
                street2 = STREET2,
                city = CITY,
                postalCode = POSTAL_CODE,
                phoneNumber = PHONE_NUMBER,
            ),
            UpsDapBlacklistFix(
                brandToken = brandToken,
                addressToken = otherAddressToken,
                street1 = STREET1,
                street2 = "",
                city = CITY,
                postalCode = POSTAL_CODE,
                phoneNumber = PHONE_NUMBER,
            ),
        )
    }

    @Test
    fun `rejects input that is not a JSON array`() {
        assertThatThrownBy { UpsDapBlacklistFixParser.parse("{not json") }
            .isIllegalArgumentException("fixesJson must be a JSON array of fixes")
    }

    @Test
    fun `rejects blank input`() {
        assertThatThrownBy { UpsDapBlacklistFixParser.parse("") }
            .isIllegalArgumentException("fixesJson must be a JSON array of fixes")
    }

    @Test
    fun `rejects an empty array`() {
        assertThatThrownBy { UpsDapBlacklistFixParser.parse("[]") }
            .isIllegalArgumentException("fixesJson must contain at least one fix")
    }

    @Test
    fun `rejects an invalid brand token`() {
        assertThatThrownBy { UpsDapBlacklistFixParser.parse("[${fixJson(brandToken = "not-a-brand")}]") }
            .isIllegalArgumentException("fixes[0].brandToken must be a brand token")
    }

    @Test
    fun `rejects an invalid address token`() {
        assertThatThrownBy { UpsDapBlacklistFixParser.parse("[${fixJson(addressToken = brandToken.id)}]") }
            .isIllegalArgumentException("fixes[0].addressToken must be an address token")
    }

    @Test
    fun `rejects a missing required field without echoing any address value`() {
        assertThatThrownBy { UpsDapBlacklistFixParser.parse("[${fixJson(city = " ")}]") }
            .isIllegalArgumentException("fixes[0].city is required")
    }

    @Test
    fun `rejects a field that is not a string`() {
        val json = "[${fixJson().replace("\"$POSTAL_CODE\"", "0")}]"

        assertThatThrownBy { UpsDapBlacklistFixParser.parse(json) }
            .isIllegalArgumentException("fixes[0].postalCode must be a string")
    }

    @Test
    fun `rejects two fixes for the same address`() {
        assertThatThrownBy { UpsDapBlacklistFixParser.parse("[${fixJson()}, ${fixJson()}]") }
            .isIllegalArgumentException("fixesJson has more than one fix for address tokens [${addressToken.id}]")
    }

    private fun fixJson(
        brandToken: String = this.brandToken.id,
        addressToken: String = this.addressToken.id,
        street2: String? = null,
        city: String = CITY,
    ): String {
        val fields = mutableMapOf(
            "brandToken" to brandToken,
            "addressToken" to addressToken,
            "street1" to STREET1,
            "city" to city,
            "postalCode" to POSTAL_CODE,
            "phoneNumber" to PHONE_NUMBER,
        )
        if (street2 != null) fields["street2"] = street2
        return gson.toJson(fields)
    }
}
