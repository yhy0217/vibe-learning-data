package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.api.ApiException.Companion.notFound
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.copyWithModificationsIf
import com.faire.core.protos.isOpenSizing
import com.faire.core.protos.isPrePack
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product.AutoCapitalization
import com.faire.product.enhanceEntriesWithDisplayTypeFromSelectableOptions
import com.faire.product_detail_page.ProductPageOptionsResolver
import com.faire.product_detail_page.producers.qualifiers.HidePreorderableProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductPrepackSettings
import com.faire.proto.data.UserTranslatedString
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)
private const val EMPTY_OPTIONS_MESSAGE = "Product left with no options after transformations"

/**
 * Layout port of the monolith's `com.faire.pdp.producers.EnhancedProductProducer`. The monolith original stays in
 * place because `ProductPageResponseProducerGraph` is still the live PDP graph until EVA-437 flips it. The option
 * pipeline lives in [ProductPageOptionsResolver].
 */
@Singleton
@RunOnRequestThread
internal class EnhancedProductProducer @Inject constructor(
    private val productPageOptionsResolver: ProductPageOptionsResolver,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        baseProductData: BaseProductProducer.BaseProductData,
        onDemandTranslatedDescription: OnDemandTranslatedDescriptionProducer.OnDemandTranslatedDescription,
        prepacksData: PrepacksProducer.PrepacksData,
        productPrepackSettings: ProductPrepackSettings,
        productAutoCapitalization: AutoCapitalization.Values?,
        @HidePreorderableProduct shouldHidePreorderableProduct: Boolean,
    ): EnhancedProductData {
        val productAfterPrepackFiltering = productPageOptionsResolver.applyPrepackOptions(
            product = baseProductData.product,
            productOrderabilityCounts = baseProductData.productOrderabilityCounts,
            prepacksData = prepacksData,
            productPrepackSettings = productPrepackSettings,
        )

        if (productAfterPrepackFiltering.options.isEmpty()) {
            logger.warn("$EMPTY_OPTIONS_MESSAGE ${productAfterPrepackFiltering.token}")
            throw notFound(
                message = EMPTY_OPTIONS_MESSAGE,
                entityToken = productAfterPrepackFiltering.token?.toToken<PRODUCT>(),
            )
        }

        val isBrandOrEmployee = sessionData.isBrand || sessionData.isAdmin || sessionData.isMakerEditor

        val enhancedProduct = productPageOptionsResolver
            .filterVisibleOptions(productAfterPrepackFiltering, isBrandOrEmployee, shouldHidePreorderableProduct)
            .copyWithModificationsIf(
                productAfterPrepackFiltering.testerPrice != null &&
                    (productAfterPrepackFiltering.isOpenSizing() || productAfterPrepackFiltering.isPrePack()),
            ) { product ->
                product.copy(testerPrice = null, testerPriceCents = null)
            }
            .let { product ->
                product.copy(
                    name = baseProductData.userTranslatedProductName.translated,
                    variationMap = product.variationMap
                        ?.enhanceEntriesWithDisplayTypeFromSelectableOptions(product.options),
                )
            }

        val productName = if (productAutoCapitalization == null) {
            baseProductData.userTranslatedProductName
        } else {
            baseProductData.userTranslatedProductName.copy(translated = productAutoCapitalization.name)
        }

        val resolvedProductDescription = onDemandTranslatedDescription.description
        val productDescription = if (productAutoCapitalization == null) {
            resolvedProductDescription
        } else {
            productAutoCapitalization.description?.let { description ->
                resolvedProductDescription?.copy(translated = description)
            }
        }

        return EnhancedProductData(
            product = enhancedProduct,
            capitalizedProductName = productName,
            capitalizedProductDescription = productDescription,
            madeIn = baseProductData.productMadeIn,
        )
    }

    data class EnhancedProductData(
        val product: Product,
        val capitalizedProductName: UserTranslatedString,
        val capitalizedProductDescription: UserTranslatedString?,
        val madeIn: Country?,
    )
}
