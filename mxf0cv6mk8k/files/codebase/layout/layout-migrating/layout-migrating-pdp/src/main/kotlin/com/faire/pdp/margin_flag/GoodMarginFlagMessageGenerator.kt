package com.faire.pdp.margin_flag

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionLocation
import com.faire.core.session.getOrDefault
import com.faire.pdp.ProductPageSetting.GOOD_MARGIN_FLAG_XP_261130
import com.faire.proto.data.PdpMarginFlag
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private const val OPTION_TOKEN_METADATA_KEY = "product_option_token"

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

/**
 * Builds the PDP good margin flag for the selected option, or null when the option does not qualify.
 *
 * Only logged-in web retailers in treatment get it. On live reads, a retailer with a qualifying option is assigned to
 * GOOD_MARGIN_FLAG_XP_261130 in either arm, and [GoodMarginFlagQualifiedRecorder] logs the option's margin and median.
 * Dark reads do not record either event. The pricing market follows the session location. Only a published option of
 * the product qualifies, so the response never hints at unpublished options or at which tokens belong to the product.
 * Any missing input, including an unreadable store, means no message, and so does any exception, which is logged so
 * the flag never fails the promo messages response, and counted in GoodMarginFlagFailureMetric.
 */
@Singleton
class GoodMarginFlagMessageGenerator @Inject internal constructor(
    private val categoryPathResolver: GoodMarginFlagCategoryPathResolver,
    private val messageResolver: GoodMarginFlagMessageResolver,
    private val optionPriceResolver: GoodMarginFlagOptionPriceResolver,
    private val qualifiedRecorder: GoodMarginFlagQualifiedRecorder,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
    private val userSessionLocationProvider: ActionScoped<UserSessionLocation>,
) {
    fun generate(
        product: Product,
        optionToken: Token<PRODUCT_OPTION>,
        sessionData: SessionData,
        retailer: Retailer?,
    ): PdpMarginFlag? {
        return generate(
            optionToken = optionToken,
            sessionData = sessionData,
            retailer = retailer,
            loadProduct = { product },
        )
    }

    fun generate(
        optionToken: Token<PRODUCT_OPTION>,
        sessionData: SessionData,
        retailer: Retailer?,
        loadProduct: () -> Product,
    ): PdpMarginFlag? {
        return try {
            generateOrNull(
                optionToken = optionToken,
                sessionData = sessionData,
                retailer = retailer,
                loadProduct = loadProduct,
            )
        } catch (e: Exception) {
            logger.warn(e, "Could not build the good margin flag", mapOf(OPTION_TOKEN_METADATA_KEY to optionToken.id))
            GoodMarginFlagFailureMetric.record(GoodMarginFlagFailureMetric.Reason.BUILD_EXCEPTION)
            null
        }
    }

    private fun generateOrNull(
        optionToken: Token<PRODUCT_OPTION>,
        sessionData: SessionData,
        retailer: Retailer?,
        loadProduct: () -> Product,
    ): PdpMarginFlag? {
        val requestInformation = requestInformationProvider.getIfInScope() ?: return null
        if (retailer == null || !requestInformation.isWeb) {
            return null
        }
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null
        val market = userSessionLocationProvider.getOrDefault().country
            ?.let { GoodMarginFlagMarketResolver.resolve(it) }
            ?: return null
        val isDarkRead = requestInformation.isPerfDarkReads
        if (isDarkRead && !settings.get(retailerSessionData, GOOD_MARGIN_FLAG_XP_261130)) return null

        val product = loadProduct()
        val option = product.options.singleOrNull { it.token == optionToken.id && it.lifecycleState == PUBLISHED }
            ?: return null
        val taxonomyTypeToken = product.taxonomyType?.token?.toToken<TAXONOMY_TYPE>() ?: return null
        val categoryPath = categoryPathResolver.resolve(taxonomyTypeToken) ?: return null

        val flag = messageResolver.resolve(
            GoodMarginFlagRequest(
                optionToken = optionToken,
                categoryPath = categoryPath,
                market = market,
                resolvePrices = {
                    optionPriceResolver.resolve(
                        product = product,
                        option = option,
                        retailerToken = retailer.token?.toToken(),
                    )
                },
            ),
        ) ?: return null

        if (isDarkRead) return flag

        val flagReturned = settings.getAndRecordAssignment(retailerSessionData, GOOD_MARGIN_FLAG_XP_261130)
        val productToken = product.token?.toToken<PRODUCT>()
        if (productToken != null) {
            qualifiedRecorder.record(
                sessionData = sessionData,
                productToken = productToken,
                optionToken = optionToken,
                market = market,
                flag = flag,
                flagReturned = flagReturned,
            )
        }
        return flag.takeIf { flagReturned }
    }
}
