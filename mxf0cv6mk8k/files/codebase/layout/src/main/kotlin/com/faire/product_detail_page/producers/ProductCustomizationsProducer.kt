package com.faire.product_detail_page.producers

import com.faire.address.toPriceGeoConstraint
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductCustomizationData
import com.faire.brand.promos.ProductData
import com.faire.brand.promos.convertOrThrow
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.money.MoneyChanger
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.CustomizationClientSupportResolver
import com.faire.product.GeoSpecificPriceRetriever
import com.faire.product.PricesMap
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ItemPromoPrice
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationsV2
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class ProductCustomizationsProducer @Inject constructor(
    private val brandProductPromoPriceCalculatorFactory: BrandProductPromoPriceCalculator.Factory,
    private val customizationClientSupportResolver: CustomizationClientSupportResolver,
    private val geoSpecificPriceRetriever: GeoSpecificPriceRetriever,
    private val moneyChanger: MoneyChanger,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
) : Producer {
    @Produces
    fun produces(
        product: Product,
        sessionData: SessionData,
        brandProductPromoPriceCalculator: BrandProductPromoPriceCalculator?,
    ): ProductCustomizations {
        val customizations = customizationClientSupportResolver.customizationsForClient(product.customizations)
        val customizationsV2 = customizationClientSupportResolver.customizationsV2ForClient(product.customizations)
        if (customizations.isEmpty() && customizationsV2 == null) {
            return ProductCustomizations(customizations = customizations, customizationsV2 = customizationsV2)
        }

        val productData = ProductData(
            brandToken = product.brandToken!!.toToken(),
            productToken = product.token!!.toToken(),
            testerPrice = null,
        )
        val calculator = (
            brandProductPromoPriceCalculator
                ?: brandProductPromoPriceCalculatorFactory.createForProducts(
                    products = setOf(productData),
                    retailerToken = sessionData.retailerToken,
                )
            ).takeUnless { it.isEmpty() }
        val charges = ChargeContext(productData, calculator, userSessionCurrencyProvider.get())

        return ProductCustomizations(
            customizations = customizations.map { priceCustomization(it, charges) },
            customizationsV2 = customizationsV2?.let { priceCustomizationsV2(it, charges) },
        )
    }

    private fun priceCustomization(customization: ProductCustomization, charges: ChargeContext): ProductCustomization {
        val withGeoCharge = customization.copy(
            additionalCharge = geoCharge(customization.brandToken, customization.additionalCharges),
        )
        val promoCharge = charges.promoCharge(ProductCustomizationData.fromProductCustomization(withGeoCharge))
        return withGeoCharge.copy(
            additionalCharge = withGeoCharge.additionalCharge?.let { moneyChanger.convert(it, charges.currency) },
            additionalPromoCharge = promoCharge?.let { moneyChanger.convertOrThrow(it, charges.currency) },
        )
    }

    private fun priceCustomizationsV2(
        customizationsV2: ProductCustomizationsV2,
        charges: ChargeContext,
    ): ProductCustomizationsV2 {
        val withGeoCharge = customizationsV2.copy(
            additionalCharge = geoCharge(customizationsV2.brandToken, customizationsV2.additionalCharges),
        )
        val promoCharge = charges.promoCharge(ProductCustomizationData.fromProductCustomizationsV2(withGeoCharge))
        return withGeoCharge.copy(
            additionalCharge = withGeoCharge.additionalCharge?.let { moneyChanger.convert(it, charges.currency) },
            additionalPromoCharge = promoCharge?.let { moneyChanger.convertOrThrow(it, charges.currency) },
        )
    }

    private fun geoCharge(
        brandToken: String?,
        additionalCharges: List<ProductCustomizationAdditionalCharge>,
    ): FaireMoney? {
        val prices = PricesMap(
            brandToken = brandToken!!.toToken<BRAND>(),
            prices = additionalCharges
                .filter { it.geoConstraint != null && it.additionalCharge != null }
                .associate { it.geoConstraint!!.toPriceGeoConstraint() to it.additionalCharge!! },
        )
        return geoSpecificPriceRetriever.get(prices = prices, retailerCountry = null, priceGeoConstraint = null)
    }

    data class ProductCustomizations(
        val customizations: List<ProductCustomization>,
        val customizationsV2: ProductCustomizationsV2?,
    )

    private class ChargeContext(
        private val productData: ProductData,
        private val calculator: BrandProductPromoPriceCalculator?,
        val currency: CurrencyUnit,
    ) {
        fun promoCharge(customization: ProductCustomizationData): ItemPromoPrice? {
            return calculator?.calculateCustomizationPromoPrice(
                product = productData,
                customization = customization,
                targetCurrency = null,
            )
        }
    }
}
