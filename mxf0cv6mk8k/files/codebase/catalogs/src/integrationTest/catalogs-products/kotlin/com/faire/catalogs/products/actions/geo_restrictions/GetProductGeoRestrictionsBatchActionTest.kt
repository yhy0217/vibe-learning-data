package com.faire.catalogs.products.actions.geo_restrictions

import com.faire.address.Country
import com.faire.api.isNotFound
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.geo_restrictions.endpoint.GetProductGeoRestrictionsBatchAction
import com.faire.catalogs.products.updateProductGeoRestrictions
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.products.GetProductGeoRestrictionsBatchRequest
import com.faire.proto.products.ProductGeoRestrictions
import com.faire.proto.products.UpdateProductGeoRestrictionsRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class GetProductGeoRestrictionsBatchActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject private lateinit var brandUserTesterFactory: BrandUserTester.Factory
    @Inject private lateinit var brandBuilderProvider: Provider<BrandBuilder>
    @Inject private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Test
    fun `returns restrictions and an empty entry for an unrestricted product`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val restrictedProduct = productBuilderProvider.get().build(brand).token!!
        val unrestrictedProduct = productBuilderProvider.get().build(brand).token!!
        val restriction = GeoConstraint(country = Country.CAN.iso3166alpha3)
        brandUser.updateProductGeoRestrictions(
            UpdateProductGeoRestrictionsRequest(
                productToken = restrictedProduct,
                geoRestrictions = listOf(restriction),
            ),
        )

        val response = brandUser.action<GetProductGeoRestrictionsBatchAction>().getProductGeoRestrictionsBatch(
            GetProductGeoRestrictionsBatchRequest(productTokens = listOf(restrictedProduct, unrestrictedProduct)),
        )

        assertThat(response.geoRestrictionsByProductToken).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                restrictedProduct to ProductGeoRestrictions(geoRestrictions = listOf(restriction)),
                unrestrictedProduct to ProductGeoRestrictions(),
            ),
        )
    }

    @Test
    fun `rejects the entire batch when one product belongs to another brand`() {
        val brand = brandBuilderProvider.get().build()
        val otherBrand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val ownedProduct = productBuilderProvider.get().build(brand).token!!
        val foreignProduct = productBuilderProvider.get().build(otherBrand).token!!

        assertThatThrownBy {
            brandUser.action<GetProductGeoRestrictionsBatchAction>().getProductGeoRestrictionsBatch(
                GetProductGeoRestrictionsBatchRequest(productTokens = listOf(ownedProduct, foreignProduct)),
            )
        }.isNotFound()
    }
}
