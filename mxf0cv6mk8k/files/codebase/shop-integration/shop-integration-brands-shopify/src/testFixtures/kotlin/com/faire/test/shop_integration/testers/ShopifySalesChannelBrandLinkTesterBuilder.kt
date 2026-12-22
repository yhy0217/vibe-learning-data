package com.faire.test.shop_integration.testers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import jakarta.inject.Inject
import misk.MiskCaller
import org.joda.money.CurrencyUnit

/**
 * This class needs to be injected via a [com.google.inject.Provider] so that each builder instance is distinct.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
class ShopifySalesChannelBrandLinkTesterBuilder @Inject internal constructor(
    private val brandsPosTesterFactory: BrandsPosTester.AssistedInjectionFactory,
    private val shopifyAppLinker: ShopifyAppLinker,
    private val transactor: Transactor,
    private val testSetupHelper: TestSetupHelper,
) {
    private var dirtyInstance = false
    private var brandToken: Token<BRAND> = Token.generate()
    private var userToken: Token<USER> = Token.generate()
    private var faireBrandCurrency = CurrencyUnit.CAD

    /**
     *  Default value matching [ShopifyAppTestDefaults]
     */
    private var shopifyStoreId: String = DEFAULT_TEST_SHOP_ID

    /**
     * Should we link this BrandTester
     */
    private var skipLinking: Boolean = false

    /**
     * When true, completes integration onboarding after linking so the brand reaches
     * PREFERENCES_SAVED. Tests that need the brand to have completed onboarding (e.g. order sync,
     * price sync) should call [completeIntegrationOnboarding] on the builder.
     */
    private var shouldCompleteIntegrationOnboarding: Boolean = false

    private var expiringAccessToken: Boolean = false

    fun brand(brandToken: Token<BRAND>): ShopifySalesChannelBrandLinkTesterBuilder {
        this.brandToken = brandToken
        return this
    }

    fun user(userToken: Token<USER>): ShopifySalesChannelBrandLinkTesterBuilder {
        this.userToken = userToken
        return this
    }

    fun shopifyStoreId(shopifyStoreId: String): ShopifySalesChannelBrandLinkTesterBuilder {
        this.shopifyStoreId = ShopifyStoreId.fromMerchantId(shopifyStoreId).merchantId
        return this
    }

    fun faireBrandCurrency(currency: CurrencyUnit): ShopifySalesChannelBrandLinkTesterBuilder {
        this.faireBrandCurrency = currency
        return this
    }

    /**
     * Keeps the PosLink in the LINKING state
     */
    fun skipLinking(): ShopifySalesChannelBrandLinkTesterBuilder {
        this.skipLinking = true
        return this
    }

    fun completeIntegrationOnboarding(): ShopifySalesChannelBrandLinkTesterBuilder {
        this.shouldCompleteIntegrationOnboarding = true
        return this
    }

    fun expiringAccessToken(): ShopifySalesChannelBrandLinkTesterBuilder {
        this.expiringAccessToken = true
        return this
    }

    fun buildBrandTester(): BrandsPosTester {
        check(!dirtyInstance) { "This class needs to be injected via a provider!" }
        dirtyInstance = true

        // In some tests before building the brand tester, we already created the brand,
        // thus avoid sending another brand event here as it could have done an implicit update
        val hasCreatedFaireBrand = transactor.callReplicaReadOnly { session ->
            FaireBrandQueries.existsWithToken(session, brandToken)
        }
        if (!hasCreatedFaireBrand) {
            testSetupHelper.createBrand(brandToken = brandToken, shopCurrency = faireBrandCurrency)
        }

        val brandPosTester = brandsPosTesterFactory.create(
            miskCaller = MiskCaller(service = SHOPIFY_SALES_CHANNEL_APP.appName),
            posIntegrationSource = SHOPIFY_SALES_CHANNEL_BRAND,
            brandToken = brandToken,
        )
        if (!skipLinking) {
            val accessToken = shopifyAppLinker.installSalesChannelApp(
                shopifyStoreId = shopifyStoreId,
                expiringAccessToken = expiringAccessToken,
            )
            brandPosTester.setAccessToken(accessToken)
            val posLinkToken = shopifyAppLinker.linkToShopifySaleChannelApp(
                brandToken = brandToken,
                shopifyStoreId = shopifyStoreId,
                userToken = userToken,
            )
            brandPosTester.posLinkToken = posLinkToken
            brandPosTester.posLinkId = transactor.callPrimaryReadOnly { session ->
                PosLinkQueries.findByToken(session, posLinkToken).id
            }

            if (shouldCompleteIntegrationOnboarding) {
                brandPosTester.completeIntegrationOnboarding()
            }
        }
        return brandPosTester
    }
}
