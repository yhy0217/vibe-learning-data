package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Product
import com.faire.restricted_products.CoreRetailerRestrictionDisclaimerGenerator
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the non-blocking taxonomy restriction warning for a product that can reach the retailer's country but
 * is subject to a restriction.
 *
 * `retailerCountry` is deliberately unqualified. Producers V3 matches an input on its qualifier as well as its type,
 * and [RetailerCountryProducer] is the only node in this graph emitting `Country?`, so qualifying this parameter
 * would leave it unsatisfiable.
 *
 * The ship-from country is parsed with [Country.from], which falls back to matching a long country name when the
 * value is not an ISO code. [ProductDisclaimersProducer] reads the same `Brand.shipsFromCountry` through the
 * stricter [Country.fromIsoCode]. The two are not interchangeable and must not be unified: a null `fromCountry`
 * still yields a restriction lookup here, so widening or narrowing the parse changes which products warn.
 */
@Singleton
internal class ProductRestrictionMessagesProducer @Inject constructor(
    private val coreRetailerRestrictionDisclaimerGenerator: CoreRetailerRestrictionDisclaimerGenerator,
) : Producer {
    @Produces
    fun produces(
        brand: Brand,
        product: Product,
        retailerCountry: Country?,
    ): InformationMessage? {
        if (retailerCountry == null) return null

        return coreRetailerRestrictionDisclaimerGenerator.getInformationMessage(
            fromCountry = Country.from(brand.shipsFromCountry),
            toCountry = retailerCountry,
            taxonomyType = product.taxonomyType,
        )
    }
}
