package com.faire.layout.samples

import com.faire.brand.ActiveLayoutBrandsCache
import com.faire.common.SupportArticle
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.layout.persistence.DbSampleRequestProductTable
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.samples.BrandSampleProgram
import com.faire.samples.BrandSampleProgramFetcher
import com.faire.samples.CoreSamplesSettings
import com.faire.samples.RetailerBrandSampleEligibilityChecker
import com.faire.samples.SampleRequestEvent
import com.faire.samples.sampleLandingPage
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandSampleProgramFetcher @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val activeLayoutBrandsCache: ActiveLayoutBrandsCache,
    private val retailerBrandSampleEligibilityChecker: RetailerBrandSampleEligibilityChecker,
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val transactor: Transactor,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) : BrandSampleProgramFetcher {
    override fun fetch(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>?,
        productName: String?,
    ): BrandSampleProgram {
        val samplesEnabled = retailerBrandSampleEligibilityChecker.canRetailerSampleFromBrandViaInbound(
            retailerToken = retailerToken,
            brandToken = brandToken,
        )

        return BrandSampleProgram(
            isSamplesEnabledForSession = samplesEnabled,
            banner = if (samplesEnabled) getBannerInfo(brandToken, productName) else null,
            isPilotGroup = retailerToken?.let { token ->
                settings.get(token, CoreSamplesSettings.RETAILER_SAMPLES_PILOT_230124)
            } ?: false,
        )
    }

    override fun getSampledProductsFromBrand(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): List<Token<PRODUCT>> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbSampleRequestProductTable) { rows ->
                val sampleRequests = join(rows.sampleRequest)
                val products = join(rows.product)

                addEq(rows.confirmed, true)
                addEq(sampleRequests.retailerToken, retailerToken)
                addEq(sampleRequests.brandToken, brandToken)
                addEq(sampleRequests.state, SampleRequestEvent.State.DELIVERED)

                addEq(products.lifecycleState, LifecycleState.PUBLISHED)
                addEq(products.state, Product.State.FOR_SALE)
                project(products.token)
            }.distinct().list()
        }
    }

    private fun getBannerInfo(brandToken: Token<BRAND>, productName: String?): BrandSampleProgram.Banner {
        val (title, message) = if (productName != null) {
            Pair(
                stringTranslator.get("sample_requests.banner.title.product_page"),
                stringTranslator.get("sample_requests.banner.message.product_page", productName),
            )
        } else {
            val brandName = activeLayoutBrandsCache.getLayoutBrands(setOf(brandToken)).getValue(brandToken).name
            Pair(
                stringTranslator.get("sample_requests.banner.title.brand_page"),
                stringTranslator.get("sample_requests.banner.message.brand_page", brandName.orEmpty()),
            )
        }

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val learnMoreLink = if (actionScopedRequestInformation.getIfInScope()?.isMobileApp == true) {
            urlFactory.supportArticle(SupportArticle.RETAILER_SAMPLES).toString()
        } else {
            urlFactory.sampleLandingPage().encodedPath
        }

        return BrandSampleProgram.Banner(
            title = title,
            message = message,
            buttonText = stringTranslator.get("sample_requests.banner.button_text"),
            ctaLink = learnMoreLink,
            ctaText = stringTranslator.get("sample_requests.banner.learn_more"),
        )
    }
}
