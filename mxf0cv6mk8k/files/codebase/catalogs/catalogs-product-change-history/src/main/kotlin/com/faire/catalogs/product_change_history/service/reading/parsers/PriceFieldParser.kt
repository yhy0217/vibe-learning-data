package com.faire.catalogs.product_change_history.service.reading.parsers

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.persistence.queries.ProductOptionPriceCurrencyQueries
import com.faire.persistence.Transactor
import com.faire.persistence.toId
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.ProductFieldChange.FieldType.RETAIL_PRICE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.faire.testing.OpenForTesting
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@OpenForTesting
@Singleton
internal class PriceFieldParser @Inject constructor(
    private val transactor: Transactor,
    private val gson: Gson,
) : FieldValueParser {
    override fun parseFieldChange(entry: ProductChangeHistoryEntryData): FieldParseResult {
        val currency = getCurrencyForPrice(entry)
            ?: return FieldParseResult.Failure(
                reason = "Currency not found for price with id ${entry.entityIdentifier}",
            )

        val oldValue = if (entry.beforeValue != null) {
            parseMoney(entry.beforeValue, currency) ?: return FieldParseResult.Failure(
                "Failed to parse money amount ${entry.beforeValue}",
            )
        } else {
            null
        }

        val newValue = if (entry.afterValue != null) {
            parseMoney(entry.afterValue, currency) ?: return FieldParseResult.Failure(
                "Failed to parse money amount ${entry.afterValue}",
            )
        } else {
            null
        }

        return FieldParseResult.Success(
            ProductFieldChange(
                priceChange = ProductFieldChange.PriceChange(
                    oldValue = oldValue,
                    newValue = newValue,
                ),
            ),
        )
    }

    private fun getCurrencyForPrice(entry: ProductChangeHistoryEntryData): CurrencyUnit? {
        return if (entry.fieldType in (setOf(WHOLESALE_PRICE, RETAIL_PRICE))) {
            getCurrencyForProductOptionPrice(entry.entityIdentifier)
        } else {
            null
        }
    }

    private fun getCurrencyForProductOptionPrice(entityIdentifier: String): CurrencyUnit? {
        return try {
            val productOptionPriceId = entityIdentifier.toId<DbCatalogProductOptionPrice>()
            transactor.callPrimaryReadOnly { session ->
                ProductOptionPriceCurrencyQueries.getCurrencyById(
                    session = session,
                    productOptionPriceId = productOptionPriceId,
                )
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun parseMoney(jsonValue: String, currency: CurrencyUnit): FaireMoney? {
        return try {
            val amountCents = gson.fromJson(jsonValue, Long::class.java)
            FaireMoney(
                amountCents = amountCents,
                currency = currency.code,
            )
        } catch (e: Exception) {
            null
        }
    }
}
