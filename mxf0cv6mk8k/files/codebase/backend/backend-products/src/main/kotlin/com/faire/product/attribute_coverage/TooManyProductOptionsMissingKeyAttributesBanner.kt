// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.attribute_coverage

import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.brand.homepage_banners.BrandHomepageBannerName
import com.faire.proto.product.ProductAttributeCoveragePhase
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FAIRE_PLUS)
internal class TooManyProductOptionsMissingKeyAttributesBanner @Inject constructor(
    stringTranslator: StringTranslator,
    urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    productAttributeCoverageService: ProductAttributeCoverageService,
) : ProductAttributeCoverageBanner(
    stringTranslator = stringTranslator,
    urlFactoryBuilderProvider = urlFactoryBuilderProvider,
    productAttributeCoverageService = productAttributeCoverageService,
    targetPhase = ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES,
    translationKeySuffix = "many_product_options_missing_key_attributes",
    notificationName = BrandHomepageBannerName.TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER,
)
