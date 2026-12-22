package com.faire.catalogs.products.actions.geo_restrictions

import com.faire.address.Country
import com.faire.api.isNotFound
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.geo_restrictions.endpoint.UpdateProductGeoRestrictionsAction
import com.faire.catalogs.products.updateProductGeoRestrictions
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AnonymousUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.products.UpdateProductGeoRestrictionsRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class UpdateProductGeoRestrictionsActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var anonymousUser: AnonymousUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var testProductToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        brandToken = brand.token
        brandUserTester = brandUserTesterFactory.signUp(brand)
        anonymousUser = anonymousUserTesterFactory.create()
        val testProduct = productBuilderProvider.get().build(brand)
        testProductToken = testProduct.token!!.toToken()
    }

    @Test
    fun `creates country-level restrictions from scratch`() {
        val constraints = listOf(
            GeoConstraint(country = Country.CAN.iso3166alpha3),
            GeoConstraint(country = Country.MEX.iso3166alpha3),
        )
        val request = UpdateProductGeoRestrictionsRequest(
            productToken = testProductToken.id,
            geoRestrictions = constraints,
        )

        val response = brandUserTester.updateProductGeoRestrictions(request)

        assertThat(response.geoRestrictions).hasSize(2)
        assertThat(response.geoRestrictions.map { it.country })
            .containsExactlyInAnyOrder(Country.CAN.iso3166alpha3, Country.MEX.iso3166alpha3)

        for (constraint in response.geoRestrictions) {
            assertThat(constraint.stateOrProvince).isNull()
            assertThat(constraint.countryGroup).isNull()
        }
    }

    @Test
    fun `throws 404 when product does not exist`() {
        val nonExistentProductToken = Token.generate<PRODUCT>()
        val request = UpdateProductGeoRestrictionsRequest(
            productToken = nonExistentProductToken.id,
            geoRestrictions = listOf(),
        )

        assertThatThrownBy {
            brandUserTester.updateProductGeoRestrictions(request)
        }.isNotFound()
    }

    @Test
    fun `throws 404 when brand does not own product`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandProduct = productBuilderProvider.get().build(otherBrand)
        val otherBrandProductToken = otherBrandProduct.token!!.toToken<PRODUCT>()

        val request = UpdateProductGeoRestrictionsRequest(
            productToken = otherBrandProductToken.id,
            geoRestrictions = listOf(),
        )

        assertThatThrownBy {
            brandUserTester.updateProductGeoRestrictions(request)
        }.isNotFound()
    }

    @Test
    fun `throws 404 when anonymous user tries to update product`() {
        val request = UpdateProductGeoRestrictionsRequest(
            productToken = testProductToken.id,
            geoRestrictions = listOf(),
        )

        assertThatThrownBy {
            anonymousUser.updateProductGeoRestrictions(brandToken, testProductToken, request)
        }.isNotFound()
    }

    @Test
    fun `throws 404 when product token in request does not match path parameter`() {
        val anotherProduct = productBuilderProvider.get().build(brandToken)
        val anotherProductToken = anotherProduct.token!!.toToken<PRODUCT>()

        val request = UpdateProductGeoRestrictionsRequest(
            productToken = anotherProductToken.id,
            geoRestrictions = listOf(),
        )

        assertThatThrownBy {
            // Call action directly to manually control path params vs request body
            brandUserTester.action<UpdateProductGeoRestrictionsAction>().updateProductGeoRestrictions(
                brandToken = brandToken,
                productToken = testProductToken,
                request = request,
            )
        }.isNotFound()
    }
}
