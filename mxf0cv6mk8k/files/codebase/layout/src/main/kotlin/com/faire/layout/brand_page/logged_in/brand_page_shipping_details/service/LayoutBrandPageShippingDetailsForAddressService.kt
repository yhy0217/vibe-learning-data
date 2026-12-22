package com.faire.layout.brand_page.logged_in.brand_page_shipping_details.service

import com.faire.brand_page.LayoutBrandPageActiveBrandFinder
import com.faire.brand_page.LayoutBrandPageShippingDetailsFactory
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.product_detail_page.producers.LayoutRetailerToRetailerProducer
import com.faire.product_detail_page.producers.RetailerProducer
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingDetails
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.retailers.insider.fromBrand
import com.faire.retailers.insider.fromRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds the shipping details for `/shipping-details/{address_token}`: ships-from, duties, DDP and free-shipping
 * sections, with no delivery estimate. The address token is not read, so any non-empty token gives the same response.
 *
 * Returns null, not an error, for an empty address token and for a missing or inactive brand.
 *
 * Stubbed until the /header producers they come from are shared:
 *  - `freeShippingDisplayText` is null, so the modal shows no evergreen free-shipping section.
 *  - The retailer carries no `orderMinimumOverrides`.
 */
@Singleton
internal class LayoutBrandPageShippingDetailsForAddressService @Inject constructor(
    private val transactor: Transactor,
    private val sessionDataProvider: SessionDataProvider,
    private val activeBrandFinder: LayoutBrandPageActiveBrandFinder,
    private val retailerProducer: RetailerProducer,
    private val layoutRetailerToRetailerProducer: LayoutRetailerToRetailerProducer,
    private val shippingDetailsFactory: LayoutBrandPageShippingDetailsFactory,
    private val insiderBenefitService: CoreInsiderBenefitService,
) {
    fun get(brandToken: Token<BRAND>, addressToken: Token<ADDRESS>): ShippingDetails? {
        if (addressToken.id.isEmpty()) return null

        val sessionData = sessionDataProvider.getOrThrow()
        val brand = transactor.callReplicaReadOnly { session ->
            activeBrandFinder.findActiveBrand(session, brandToken, sessionData)
        } ?: return null

        val retailer = layoutRetailerToRetailerProducer.produces(retailerProducer.produces(sessionData))

        return shippingDetailsFactory.buildForAddress(
            brand = brand,
            retailer = retailer,
            insiderBrandBenefits = getInsiderBrandBenefits(retailer, brand),
            freeShippingDisplayText = null,
        )
    }

    private fun getInsiderBrandBenefits(
        retailer: Retailer?,
        brand: Brand,
    ): Map<Token<BRAND>, ApplicableMembershipBenefits> {
        if (retailer == null) return mapOf()

        val insiderRetailer = CoreInsiderBenefitService.InsiderBenefitServiceRetailer.fromRetailer(retailer)
        val insiderBrand = InsiderBenefitsFetcherBrand.fromBrand(brand)

        return try {
            insiderBenefitService.getBenefitsByBrands(insiderRetailer, listOf(insiderBrand))
        } catch (_: Exception) {
            mapOf()
        }
    }
}
