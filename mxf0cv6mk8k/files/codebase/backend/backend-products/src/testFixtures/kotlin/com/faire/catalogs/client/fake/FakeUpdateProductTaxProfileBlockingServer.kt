package com.faire.catalogs.client.fake

import com.faire.address.Country
import com.faire.catalogs.products.createProductOptionTaxProfile
import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.singleProductOrNull
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisClient
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisUpdateProductTaxProfileBlockingServer
import com.faire.catalogs.proto.UpdateProductTaxProfileRequest
import com.faire.catalogs.proto.UpdateProductTaxProfileResponse
import com.faire.common.ReducedTaxRate
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.persistence.Transactor
import com.faire.product.DbProductTaxProfile
import com.faire.product.ProductTaxProfileQueries
import com.faire.proto.data.TaxConfiguration
import com.google.common.hash.HashCode
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeUpdateProductTaxProfileBlockingServer @Inject internal constructor(
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val transactor: Transactor,
    private val serviceEventFixture: ServiceEventFixture,
) : CatalogsRPCServiceMigratingApisUpdateProductTaxProfileBlockingServer {

    override fun UpdateProductTaxProfile(request: UpdateProductTaxProfileRequest): UpdateProductTaxProfileResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceMigratingApisClient::UpdateProductTaxProfile, request)

        val taxConfiguration = request.taxConfiguration!!
        val reducedTaxRates = getReducedRatesFromTaxConfiguration(taxConfiguration)
        val parsedEveryCountryRate = taxConfiguration.countryRates.isNotEmpty() &&
            reducedTaxRates.size == taxConfiguration.countryRates.size &&
            reducedTaxRates.distinctBy { it.country }.size == reducedTaxRates.size
        require(parsedEveryCountryRate) {
            "Unable to parse reduced rates from tax configuration: $taxConfiguration"
        }
        val reducedTaxRateHash = fetchOrCreateProductTaxProfileHash(reducedTaxRates)

        val productToken = request.productToken!!.toToken<PRODUCT>()
        val product = serviceEventFixture.singleProductOrNull(productToken)
            ?: throw IllegalStateException("Product not found for token: $productToken")
        val options = serviceEventFixture.getProductOptionsByProduct(productToken)
        for (option in options) {
            serviceEventFixture.createProductOptionTaxProfile(
                optionToken = option.token,
                brandToken = product.brandToken,
                reducedRatesHash = HashCode.fromBytes(reducedTaxRateHash).toString(),
            )
        }

        return UpdateProductTaxProfileResponse()
    }

    private fun getReducedRatesFromTaxConfiguration(taxConfiguration: TaxConfiguration): List<ReducedTaxRate> {
        return taxConfiguration.countryRates.mapNotNull { (countryCode, rate) ->
            val country = Country.fromIsoCode(countryCode)
            if (country == null) {
                return@mapNotNull null
            }

            val reducedRate = ReducedTaxRate.getAllReducedTaxRates(country).singleOrNull { it.rate == rate }
            return@mapNotNull reducedRate
        }
    }

    private fun fetchOrCreateProductTaxProfileHash(reducedTaxRates: List<ReducedTaxRate>): ByteArray {
        return transactor.callPrimary { session ->
            val reducedRatesHash = ReducedTaxRate.hashReducedTaxRates(reducedTaxRates)
            val existingProfile = ProductTaxProfileQueries.singleOrNullByReducedRatesHash(session, reducedRatesHash)

            if (existingProfile != null) {
                existingProfile.reduceRatesSha256Hash
            } else {
                DbProductTaxProfile.create(session, reducedTaxRates).reduceRatesSha256Hash
            }
        }
    }
}
