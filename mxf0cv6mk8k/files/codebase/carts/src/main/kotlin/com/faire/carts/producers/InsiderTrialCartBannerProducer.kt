package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.hasAnyFreeShipping
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartPreview
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.retailers.insider.CoreInsiderNuxService
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_KEY_ICON_URL
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_NUX_XP_260508
import com.faire.retailers.insider.InsiderExperienceState
import com.faire.retailers.insider.InsiderMessageBannerFactory
import com.faire.retailers.insider.InsiderSettingV2.INSIDER_SURFACE_COLOR
import com.faire.retailers.insider.getLatestMembership
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

// Only the first 10 brand carts are scanned for IFS brands; matches the product spec's CTA heuristic.
private const val FIRST_N_BRAND_CARTS_SCANNED = 10
private const val NO_BRAND_COUNT_TITLE_VARIANT = 0

@Singleton
@TagProductArea(ProductArea.CART)
internal class InsiderTrialCartBannerProducer @Inject constructor(
    private val settings: Settings,
    private val coreInsiderNuxService: CoreInsiderNuxService,
    private val stringTranslator: StringTranslator,
    private val clock: Clock,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val bannerFactory: InsiderMessageBannerFactory,
) : Producer {
    @Produces
    fun produce(
        sessionData: SessionData,
        retailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        brandCartsPreviews: List<BrandCartPreview>,
        applicableBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
    ): InformationMessage? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null
        // Non-assigning read of the NUX experiment, matching its usage elsewhere. Do not switch to
        // getAndRecordAssignment here.
        if (!settings.get(retailerSessionData, INSIDER_NUX_XP_260508)) return null

        val params = validatedGetCartRequest.retrievalParams
        val isPaginatedFollowUpPage = params is PaginatedFilteredBrandCartRetrievalParams && params.cursor != null
        if (isPaginatedFollowUpPage) return null

        val experienceState = coreInsiderNuxService.getInsiderExperienceState(
            retailer.token,
            retailer.insiderMemberships,
        )
        if (experienceState != InsiderExperienceState.TRIAL) return null
        if (!coreInsiderNuxService.isEnrolledOnOrAfterNuxLaunch(retailer.insiderMemberships)) return null

        val trialingMembership = retailer.insiderMemberships.getLatestMembership() ?: return null
        val daysRemaining = coreInsiderNuxService.getTrialDaysRemaining(
            trialingMembership,
            clock.currentDateTime(),
        ) ?: return null

        val firstIfsBrandTokenInWindow = brandCartsPreviews.asSequence()
            .take(FIRST_N_BRAND_CARTS_SCANNED)
            .mapNotNull { it.brandToken?.toToken<BRAND>() }
            .firstOrNull { applicableBenefitsByBrand[it]?.hasAnyFreeShipping() == true } ?: return null

        val brandTokensOnPage = brandCartsPreviews.mapNotNull { it.brandToken?.toToken<BRAND>() }
        val allBrandsOnPageAreIfs = brandTokensOnPage.isNotEmpty() && brandTokensOnPage.all {
            applicableBenefitsByBrand[it]?.hasAnyFreeShipping() == true
        }
        val ctaUri = if (!allBrandsOnPageAreIfs) {
            urlFactoryBuilderProvider.get()
                .build(true)
                .brandCart(firstIfsBrandTokenInWindow)
                .toString()
        } else {
            null
        }

        return buildBanner(
            daysRemaining = daysRemaining,
            ctaUri = ctaUri,
        )
    }

    private fun buildBanner(
        daysRemaining: Int,
        ctaUri: String?,
    ): InformationMessage {
        val title = stringTranslator.get(
            "cart.insider_trial_banner.title",
            // Existing generated locale files still use ICU plural syntax until translations refresh.
            mapOf("numberOfBrands" to NO_BRAND_COUNT_TITLE_VARIANT),
        )
        val text = stringTranslator.get("cart.insider_trial_banner.message", mapOf("days" to daysRemaining))
        val action = ctaUri?.let {
            InsiderMessageBannerFactory.Cta(label = stringTranslator.get("cart.insider_trial_banner.cta"), url = it)
        }
        val backgroundColor = settings.get(INSIDER_SURFACE_COLOR)
        return InformationMessage(
            title = title,
            text = text,
            type = INSIDER_UPSELL,
            ctaText = action?.label,
            helpLinkUri = ctaUri,
            backgroundColor = backgroundColor,
            iconUrl = settings.get(INSIDER_KEY_ICON_URL),
            banner = bannerFactory.buildInsider(
                backgroundColor = backgroundColor,
                label = title,
                htmlText = text,
                cta = action,
            ),
        )
    }
}
