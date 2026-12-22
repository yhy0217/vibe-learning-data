package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import javax.persistence.AttributeConverter

private const val ENTRY_DELIMITER = ","
private const val KEY_VALUE_DELIMITER = ":"

data class PrepackRecipe(
    val quantitiesByOption: Map<Token<PRODUCT_OPTION>, Long>,
) {
    init {
        require(quantitiesByOption.isNotEmpty()) { "Prepack recipe must contain at least one option" }
        require(quantitiesByOption.values.all { it > 0L }) { "Prepack recipe quantities must be positive" }
    }

    fun toCanonicalString(): String {
        return quantitiesByOption.entries
            .sortedBy { it.key.id }
            .joinToString(ENTRY_DELIMITER) { (optionToken, quantity) ->
                "${optionToken.id}$KEY_VALUE_DELIMITER$quantity"
            }
    }

    companion object {
        fun parse(raw: String): PrepackRecipe {
            require(raw.isNotBlank()) { "Prepack recipe must not be blank" }
            val quantitiesByOption = linkedMapOf<Token<PRODUCT_OPTION>, Long>()
            for (entry in raw.split(ENTRY_DELIMITER)) {
                val parts = entry.split(KEY_VALUE_DELIMITER)
                require(parts.size == 2) { "Invalid prepack recipe entry: $entry" }
                val optionToken = parts[0].toToken<PRODUCT_OPTION>()
                val quantity = parts[1].toLongOrNull()
                    ?: throw IllegalArgumentException("Invalid prepack recipe quantity in entry: $entry")
                require(optionToken !in quantitiesByOption) {
                    "Duplicate option token in prepack recipe: ${optionToken.id}"
                }
                quantitiesByOption[optionToken] = quantity
            }
            return PrepackRecipe(quantitiesByOption)
        }
    }
}

class PrepackRecipeConverter : AttributeConverter<PrepackRecipe, String> {
    override fun convertToDatabaseColumn(attribute: PrepackRecipe?): String? {
        return attribute?.toCanonicalString()
    }

    override fun convertToEntityAttribute(dbData: String?): PrepackRecipe? {
        return dbData?.takeIf { it.isNotBlank() }?.let { PrepackRecipe.parse(it) }
    }
}
