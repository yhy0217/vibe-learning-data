package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.api.isBadRequest
import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.persistence.geo_restrictions.service.ProductGeoRestrictionsService
import com.faire.catalogs.products.endpoint.ProductBatchUpdateApiHelper
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.external.DbBatchOperationTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BULK_ACTIONS)
internal class ProductBatchUpdateApiHelperGeoRestrictionsTest {
    @MiskTestModule
    private val module = CatalogsBuildersComponentTestModule

    @Inject private lateinit var brandBuilderProvider: Provider<BrandBuilder>
    @Inject private lateinit var productBuilderProvider: Provider<ProductBuilder>
    @Inject private lateinit var sessionDataProvider: TestSessionDataProvider
    @Inject private lateinit var helper: ProductBatchUpdateApiHelper
    @Inject private lateinit var geoRestrictionsService: ProductGeoRestrictionsService
    @Inject private lateinit var transactor: Transactor

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        brandToken = brand.token
        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
    }

    @Test
    fun `rejects an unmapped country with a field-specific bad request`() {
        val unknownCountry = ISO3166Alpha3.ISO3166ALPHA3_UNKNOWN
        assertThat(Country.fromIsoCode(unknownCountry)).isNull()
        sessionDataProvider.setBrandUser(brandToken = brandToken)

        assertThatThrownBy {
            helper.submitBatchProductUpdate(brandToken, requestFor(unknownCountry))
        }.isBadRequest(
            message = "Geo restrictions update failed: ${productToken.id}: Invalid country code: ${unknownCountry.name}",
            field = "geoRestrictions",
        )
    }

    @Test
    fun `rejects a non-owner before geo validation without creating a batch or changing restrictions`() {
        val storedRestriction = GeoConstraint(country = ISO3166Alpha3.CAN)
        geoRestrictionsService.updateGeoRestrictions(productToken, brandToken, listOf(storedRestriction))
        val submittingBrandToken = brandBuilderProvider.get().build().token
        val submittingUserToken = sessionDataProvider.setBrandUser(brandToken = submittingBrandToken).userToken!!

        assertThatThrownBy {
            helper.submitBatchProductUpdate(submittingBrandToken, requestFor(ISO3166Alpha3.ISO3166ALPHA3_UNKNOWN))
        }.isBadRequest("Invalid products in batch update")

        val hasBatchOperation = transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                createYawnCriteria(DbBatchOperationTable) { addEq(it.userToken, submittingUserToken) }.exists()
            }
        }
        assertThat(hasBatchOperation).isFalse()
        assertThat(geoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken))
            .containsExactly(storedRestriction)
    }

    private fun requestFor(country: ISO3166Alpha3): SubmitProductBatchUpdateRequest {
        return SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = productToken.id,
                    patchGeoRestrictions = true,
                    geoRestrictions = listOf(GeoConstraint(country = country)),
                ),
            ),
        )
    }
}
