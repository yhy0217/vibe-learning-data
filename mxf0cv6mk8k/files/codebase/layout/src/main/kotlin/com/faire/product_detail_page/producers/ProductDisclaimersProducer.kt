package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.SupportArticle
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product.MaskSafetyNoticeProvider
import com.faire.proto.data.Brand
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.Product
import com.faire.restricted_products.CoreRetailerRestrictionDisclaimerGenerator
import com.faire.settings.Settings
import com.faire.taxonomy.TaxonomyCoreSettings.TAXONOMY_TYPES_TOKENS_FOR_CBD
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the product page's disclaimers — taxonomy restriction, then mask safety, then CBD.
 *
 * `retailerCountry` is deliberately unqualified. Producers V3 matches an input on its qualifier as well as its type,
 * and [RetailerCountryProducer] is the only node in this graph emitting `Country?`, so qualifying this parameter
 * would leave it unsatisfiable.
 */
@Singleton
@RunOnRequestThread
internal class ProductDisclaimersProducer @Inject constructor(
    private val coreRetailerRestrictionDisclaimerGenerator: CoreRetailerRestrictionDisclaimerGenerator,
    private val maskSafetyNoticeProvider: MaskSafetyNoticeProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        product: Product,
        brand: Brand,
        retailerCountry: Country?,
    ): List<Disclaimer> {
        return listOfNotNull(
            retailerCountry?.let { getRetailerRestrictionDisclaimer(product, brand, it) },
            getMaskSafetyDisclaimer(product),
            getCBDProductDisclaimer(product),
        )
    }

    private fun getMaskSafetyDisclaimer(product: Product): Disclaimer? {
        if (actionScopedRequestInformation.getIfInScope()?.isMobileApp == true) return null
        val productNotice = maskSafetyNoticeProvider.maybeGetMaskAlertForProduct(product) ?: return null

        return Disclaimer(
            title = productNotice.title,
            message = productNotice.body,
            type = Disclaimer.Type.FACE_MASK,
        )
    }

    private fun getRetailerRestrictionDisclaimer(product: Product, brand: Brand, retailerCountry: Country): Disclaimer? {
        val brandCountry = Country.fromIsoCode(brand.shipsFromCountry)
        val restriction = coreRetailerRestrictionDisclaimerGenerator.getDisclaimerForProduct(
            product = product,
            fromCountry = brandCountry,
            toCountry = retailerCountry,
        )

        return restriction?.copy(type = restriction.type ?: Disclaimer.Type.REGION_RESTRICTION)
    }

    private fun getCBDProductDisclaimer(product: Product): Disclaimer? {
        val cbdTaxonomyTypeTokens = settings.get(TAXONOMY_TYPES_TOKENS_FOR_CBD)
        val productTaxonomyTypeToken = product.taxonomyType?.token?.toToken<TAXONOMY_TYPE>()
        if (productTaxonomyTypeToken !in cbdTaxonomyTypeTokens) return null

        return Disclaimer(
            message = stringTranslator.get("disclaimer.cbd.message"),
            helpText = stringTranslator.get("disclaimer.cbd.cta"),
            helpLink = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
                .supportArticle(SupportArticle.CBD_PRODUCT_CONSIDERATIONS).toString(),
        )
    }
}
