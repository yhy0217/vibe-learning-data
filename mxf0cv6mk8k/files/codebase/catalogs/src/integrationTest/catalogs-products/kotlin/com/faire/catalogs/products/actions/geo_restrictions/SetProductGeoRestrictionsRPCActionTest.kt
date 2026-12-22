package com.faire.catalogs.products.actions.geo_restrictions

import com.faire.address.Country
import com.faire.api.isGrpcInvalidArgument
import com.faire.api.isGrpcNotFound
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.products.getProductGeoRestrictions
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.SetProductGeoRestrictionsRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.StateOrProvince
import com.faire.proto.geo.GeoConstraint
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * The service-to-service twin of [UpdateProductGeoRestrictionsActionTest]. That one covers the browser
 * endpoint, which authorizes against a session; this one has no session, so brand ownership and the
 * request validation are the action's own job.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class SetProductGeoRestrictionsRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandToken = brand.token
        brandUserTester = brandUserTesterFactory.signUp(brand)
        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
    }

    @Test
    fun `sets country and state restrictions on a product owned by the brand`() {
        val response = setRestrictions(
            GeoConstraint(country = Country.CAN.iso3166alpha3),
            GeoConstraint(country = Country.USA.iso3166alpha3, stateOrProvince = StateOrProvince.USA_CA),
        )

        assertThat(response.geoRestrictions).containsExactlyInAnyOrder(
            GeoConstraint(country = Country.CAN.iso3166alpha3),
            GeoConstraint(country = Country.USA.iso3166alpha3, stateOrProvince = StateOrProvince.USA_CA),
        )
        assertThat(storedRestrictions()).containsExactlyInAnyOrder(
            GeoConstraint(country = Country.CAN.iso3166alpha3),
            GeoConstraint(country = Country.USA.iso3166alpha3, stateOrProvince = StateOrProvince.USA_CA),
        )
    }

    @Test
    fun `returns not found when the product is not owned by the brand`() {
        val otherBrand = brandBuilderProvider.get().build()

        assertThatThrownBy {
            catalogsRPCServiceClient.SetProductGeoRestrictions().executeBlocking(
                SetProductGeoRestrictionsRequest(
                    brandToken = otherBrand.token.id,
                    productToken = productToken.id,
                    geoRestrictions = listOf(GeoConstraint(country = Country.CAN.iso3166alpha3)),
                ),
            )
        }.isGrpcNotFound()

        assertThat(storedRestrictions()).isEmpty()
    }

    @Test
    fun `returns invalid argument when brandToken is missing`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.SetProductGeoRestrictions().executeBlocking(
                SetProductGeoRestrictionsRequest(
                    productToken = productToken.id,
                    geoRestrictions = listOf(GeoConstraint(country = Country.CAN.iso3166alpha3)),
                ),
            )
        }.isGrpcInvalidArgument("brandToken")
    }

    /**
     * The status-code case that matters. The service layer answers a bad pair with `require`, which is a
     * 500. Validating in the action first means the caller gets an invalid-argument it can surface as the
     * field-scoped 400 an external API needs.
     */
    @Test
    fun `returns invalid argument when the state does not belong to the country`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.SetProductGeoRestrictions().executeBlocking(
                SetProductGeoRestrictionsRequest(
                    brandToken = brandToken.id,
                    productToken = productToken.id,
                    geoRestrictions = listOf(
                        GeoConstraint(
                            country = Country.USA.iso3166alpha3,
                            stateOrProvince = StateOrProvince.CAN_ON,
                        ),
                    ),
                ),
            )
        }.isGrpcInvalidArgument("State CAN_ON does not belong to country USA")

        assertThat(storedRestrictions()).isEmpty()
    }

    private fun setRestrictions(vararg geoRestrictions: GeoConstraint) =
        catalogsRPCServiceClient.SetProductGeoRestrictions().executeBlocking(
            SetProductGeoRestrictionsRequest(
                brandToken = brandToken.id,
                productToken = productToken.id,
                geoRestrictions = geoRestrictions.toList(),
            ),
        )

    private fun storedRestrictions(): List<GeoConstraint> {
        return brandUserTester.getProductGeoRestrictions(brandToken, productToken).geoRestrictions
    }
}
