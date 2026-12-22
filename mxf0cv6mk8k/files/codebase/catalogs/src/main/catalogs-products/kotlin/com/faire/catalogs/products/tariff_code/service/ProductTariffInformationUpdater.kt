package com.faire.catalogs.products.tariff_code.service

import com.faire.address.Country
import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.persistence.entities.DbCatalogPhysicalMeasurements
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.proto.data.UpdateProductTariffInformationRequest.ProductTariffInformation
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.proto.measurements.Weight
import com.faire.service.LocalizedMessage
import com.faire.taxes.TariffCodeValidator
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Updates the tariff information of products.
 */
@Singleton
@TagProductArea(ProductArea.TARIFF_CODES)
internal class ProductTariffInformationUpdater @Inject constructor(
    private val wireAdapter: WireAdapter,
    private val transactor: Transactor,
    private val tariffCodeValidator: TariffCodeValidator,
    private val dbProductOptionPhysicalMeasurementsFactory: DbCatalogPhysicalMeasurements.Factory,
    private val productApiAuthorizationHelper: ProductApiAuthorizationHelper,
) {
    fun update(
        brandToken: Token<BRAND>,
        tariffInformationByProductToken: Map<String, ProductTariffInformation>,
    ): List<Product> {
        // Convert to a list of Pairs then truncate the list to avoid both too many and long transactions.
        // A Pair of Product Token String and ProductTariffInformation represents a request to update tariff info for a
        // product with that token
        val validatedTariffInformationChunks = tariffInformationByProductToken
            .mapKeys { (productTokenString) ->
                productTokenString.toToken<PRODUCT>()
            }
            .asSequence()
            .chunked(100) { validateTariffInformationChunk(brandToken, it) }

        return validatedTariffInformationChunks.flatMap { validatedTariffInformation ->
            transactor.callPrimary { session ->
                validatedTariffInformation.map { (productToken, validatedTariffInformation) ->
                    val dbProduct = ProductQueries.findByToken(session, productToken)
                    update(
                        session = session,
                        dbProduct = dbProduct,
                        validatedTariffInformation = validatedTariffInformation,
                    )
                }
            }
        }.toList()
    }

    private fun validateTariffInformationChunk(
        brandToken: Token<BRAND>,
        tariffInformationAndProductTokenChunk: List<Map.Entry<Token<PRODUCT>, ProductTariffInformation>>,
    ): Map<Token<PRODUCT>, ValidatedProductTariffInformation> {
        val productTokens = tariffInformationAndProductTokenChunk.map { it.key }
        productApiAuthorizationHelper.checkCallerAccessToProducts(brandToken, productTokens)
        val validatedTariffCodes = tariffCodeValidator.validateAll(
            tariffInformationAndProductTokenChunk.flatMap { (_, tariffInformation) ->
                tariffInformation.tariffInformationByOptionToken.values.mapNotNull { it.tariffCode }
            }.filter { it.isNotEmpty() },
        )

        return tariffInformationAndProductTokenChunk.associate { tariffInformationAndProductToken ->
            // For each requested update, validate the provided new tariff information
            val productToken = tariffInformationAndProductToken.key
            val validatedProductTariffInformation = validateTariffInformation(
                productToken = productToken,
                tariffInformation = tariffInformationAndProductToken.value,
                validatedTariffCodes = validatedTariffCodes,
            )

            productToken to validatedProductTariffInformation
        }
    }

    private fun validateTariffInformation(
        productToken: Token<PRODUCT>,
        tariffInformation: ProductTariffInformation,
        validatedTariffCodes: Map<String, String?>,
    ): ValidatedProductTariffInformation {
        val madeInCountry = tariffInformation.madeInCountry
            ?.let { Country.from(it) ?: throw badRequest("$it isn't a valid country code") }

        val tariffInformationByOptionToken = tariffInformation.tariffInformationByOptionToken
            .mapKeys { (optionToken) -> optionToken.toToken<PRODUCT_OPTION>() }
            .mapValues { (_, optionTariffInformation) ->
                ValidatedProductOptionTariffInformation(
                    tariffCode = optionTariffInformation.tariffCode?.let { tariffCode ->
                        validateTariffCode(tariffCode, validatedTariffCodes)
                    },
                    weight = optionTariffInformation.weight
                        ?: optionTariffInformation.weightInPounds?.let { Weight(it, POUNDS) },
                )
            }

        return ValidatedProductTariffInformation(
            productToken = productToken,
            madeInCountry = madeInCountry,
            tariffInformationByOptionToken = tariffInformationByOptionToken,
        )
    }

    private fun validateTariffCode(
        tariffCode: String,
        validatedTariffCodes: Map<String, String?>,
    ): ValidatedTariffCode? {
        if (tariffCode.isEmpty()) return null

        val validatedTariffCode = validatedTariffCodes.getValue(tariffCode)
            ?: throw ProductTariffInformationUpdaterServiceException(
                ProductTariffInformationUpdaterServiceException.Type.HS6_TARIFF_CODE_UPDATE_EXCEPTION,
                LocalizedMessage("ProductTariffInformationUpdaterServiceException.INVALID_HS6_TARIFF_CODE"),
            )
        return ValidatedTariffCode(validatedTariffCode)
    }

    private fun update(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        validatedTariffInformation: ValidatedProductTariffInformation,
    ): Product {
        dbProduct.madeInCountry = validatedTariffInformation.madeInCountry
        session.update(dbProduct)

        val dbOptionsMap = dbProduct.optionsIncludingDeleted.associateBy { it.token }

        for ((optionToken, optionTariffInformation) in validatedTariffInformation.tariffInformationByOptionToken) {
            val dbOption = dbOptionsMap[optionToken]
                ?: throw badRequest("$optionToken is not an option of product ${dbProduct.token}")

            val weight = optionTariffInformation.weight
            if (weight != null) {
                val measurements = wireAdapter.toWire(dbOption.physicalMeasurements)
                dbProductOptionPhysicalMeasurementsFactory.update(
                    session = session,
                    dbMeasurements = dbOption.physicalMeasurements,
                    measurements = measurements.copy(weight = weight.weightValue, massUnit = weight.weightUnit),
                )
            }

            val tariffCode = optionTariffInformation.tariffCode
            if (tariffCode != null) {
                dbOption.tariffCode = tariffCode.value
            }

            session.update(dbOption)
        }

        session.flush()

        val updatedProduct = wireAdapter.toWire(dbProduct)

        // add the deleted & updated options back into the response
        // don't add all the deleted options as that could be thousands
        val updatedOptionTokens = updatedProduct.options.mapToSet { it.token!!.toToken<PRODUCT_OPTION>() }
        val requestedOptionTokens = validatedTariffInformation.tariffInformationByOptionToken.map { it.key }
        val optionTokensToAdd = requestedOptionTokens - updatedOptionTokens

        return updatedProduct.copy(
            options = updatedProduct.options + wireAdapter.toWire(optionTokensToAdd.map { dbOptionsMap.getValue(it) }),
        )
    }

    private data class ValidatedProductTariffInformation(
        val productToken: Token<PRODUCT>,
        val madeInCountry: Country?,
        val tariffInformationByOptionToken: Map<Token<PRODUCT_OPTION>, ValidatedProductOptionTariffInformation>,
    )

    private data class ValidatedProductOptionTariffInformation(
        val tariffCode: ValidatedTariffCode?,
        val weight: Weight?,
    )

    @JvmInline
    private value class ValidatedTariffCode(
        val value: String,
    )
}
