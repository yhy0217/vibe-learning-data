package com.faire.product_detail_page.producers

import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.pdp.auto_capitalization.PdpAutoCapitalizationFactoryDataLoader
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.AutoCapitalization
import com.faire.product.AutoCapitalization.DescriptionCapitalizationState.ALL_UPPER_OR_LOWER_CASE_ONLY
import com.faire.product.AutoCapitalizationFactory
import com.faire.product.ProductDescriptionSettings.PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613
import com.faire.proto.data.Brand
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductAutoCapitalizationValuesProducer @Inject constructor(
    private val autoCapitalizationFactory: AutoCapitalizationFactory<
        PdpAutoCapitalizationFactoryDataLoader.ProductData,
        PdpAutoCapitalizationFactoryDataLoader,
        >,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        baseProductData: BaseProductProducer.BaseProductData,
        onDemandTranslatedDescription: OnDemandTranslatedDescriptionProducer.OnDemandTranslatedDescription,
        brand: Brand,
        sessionData: SessionData,
    ): AutoCapitalization.Values? {
        val retailerToken = sessionData.retailerToken ?: return null
        if (!settings.get(retailerToken, PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613)) return null

        val product = baseProductData.product
        // Capitalize the resolved viewer-locale description (not the raw DB column) so capitalization runs on
        // the text we actually display.
        val autoCapitalizationProduct = PdpAutoCapitalizationFactoryDataLoader.ProductData(
            productToken = product.token!!.toToken(),
            productName = baseProductData.userTranslatedProductName.translated!!,
            productDescription = onDemandTranslatedDescription.description?.translated,
            replacedName = null,
            replacedDescription = null,
            brandName = brand.name!!,
        )

        val autoCapitalization = autoCapitalizationFactory.computeCapitalization(
            products = setOf(autoCapitalizationProduct),
            retailerToken = retailerToken,
            // irrelevant since the data loader doesn't use it
            shouldLoadDescription = false,
        )

        return autoCapitalization.capitalize(
            productToken = product.token!!.toToken(),
            // Intentionally not capitalizing description because this has led to a bug: FD-161031
            capitalizeDescription = ALL_UPPER_OR_LOWER_CASE_ONLY,
        )
    }
}
