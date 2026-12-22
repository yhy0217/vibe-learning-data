package com.faire.shipping.backfills.ups_dap

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.proto.data.Address
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser

internal data class UpsDapBlacklistFix(
    val brandToken: Token<BRAND>,
    val addressToken: Token<ADDRESS>,
    val street1: String,
    val street2: String,
    val city: String,
    val postalCode: String,
    val phoneNumber: String,
) {
    fun applyTo(address: Address): Address {
        return address.copy(
            address1 = street1,
            address2 = street2,
            city = city,
            postalCode = postalCode,
            phoneNumber = phoneNumber,
        )
    }
}

internal object UpsDapBlacklistFixParser {
    fun parse(fixesJson: String): List<UpsDapBlacklistFix> {
        val rawFixes = try {
            JsonParser.parseString(fixesJson)
        } catch (_: JsonParseException) {
            null
        }
        require(rawFixes != null && rawFixes.isJsonArray) { "fixesJson must be a JSON array of fixes" }
        require(rawFixes.asJsonArray.size() > 0) { "fixesJson must contain at least one fix" }

        val fixes = rawFixes.asJsonArray.mapIndexed { index, rawFix -> toFix(rawFix, index) }
        val duplicateAddressTokens = fixes.groupBy { it.addressToken }.filterValues { it.size > 1 }.keys
        require(duplicateAddressTokens.isEmpty()) {
            "fixesJson has more than one fix for address tokens ${duplicateAddressTokens.map { it.id }}"
        }
        return fixes
    }

    private fun toFix(rawFix: JsonElement, index: Int): UpsDapBlacklistFix {
        require(rawFix.isJsonObject) { "fixes[$index] must be an object" }
        val fields = rawFix.asJsonObject
        val brandToken = fields.optionalString(index, "brandToken")
        val addressToken = fields.optionalString(index, "addressToken")
        require(brandToken?.isValidTokenOf(BRAND) == true) { "fixes[$index].brandToken must be a brand token" }
        require(addressToken?.isValidTokenOf(ADDRESS) == true) { "fixes[$index].addressToken must be an address token" }
        return UpsDapBlacklistFix(
            brandToken = brandToken.toToken(),
            addressToken = addressToken.toToken(),
            street1 = fields.requiredString(index, "street1"),
            street2 = fields.optionalString(index, "street2")?.trim().orEmpty(),
            city = fields.requiredString(index, "city"),
            postalCode = fields.requiredString(index, "postalCode"),
            phoneNumber = fields.requiredString(index, "phoneNumber"),
        )
    }

    private fun JsonObject.requiredString(index: Int, field: String): String {
        val value = optionalString(index, field)?.trim()
        require(!value.isNullOrEmpty()) { "fixes[$index].$field is required" }
        return value
    }

    private fun JsonObject.optionalString(index: Int, field: String): String? {
        val value = get(field)
        if (value == null || value.isJsonNull) return null
        require(value.isJsonPrimitive && value.asJsonPrimitive.isString) { "fixes[$index].$field must be a string" }
        return value.asString
    }
}
