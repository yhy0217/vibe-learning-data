package com.faire.layout

import com.faire.brand.catalog.BrandCatalogCurrencyProvider
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.localization.BrandPreviewLocales
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.ActionScopedUserSessionLocationProvider
import com.faire.core.session.FakeUserSessionLocationProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.UserSessionLocation
import com.faire.core.session.UserSessionLocationProvider
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.misk.common.ForTestsAutoCloser
import com.faire.misk.logging.MinimalTestLoggingModule
import com.faire.money.MoneyChanger
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.prepack.PrePackUtils
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.proto.data.FaireMoney
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.TestSettingsModule
import com.faire.test.DefaultFaireTestModule
import com.google.inject.TypeLiteral
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import misk.scope.ActionScopedProviderModule
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.extension.AfterEachCallback

/**
 * A minimal test module for tests that require access to settings
 */
internal class LayoutComponentTestModule(
    // All params default false. Only install what you need
    private val installSettingsModules: Boolean = false,
    private val installFakeMoneyChanger: Boolean = false,
    private val installFakeUserSessionLocationProvider: Boolean = false,
    private val installFakeLayoutCompilerContext: Boolean = false,
) : KAbstractModule() {
    override fun configure() {
        install(MinimalTestLoggingModule)

        if (installSettingsModules) {
            install(DefaultFaireTestModule())
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(FakeAudienceProfileLookupModule)
            install(FakeCaffeineProviderModule())
            install(TestSessionDataProviderModule())
            install(TestSettingsModule())

            bind<Transactor>().toInstance(FakeTransactor)
        }

        if (installFakeMoneyChanger) {
            bind<BrandCatalogCurrencyProvider>().toInstance(fakeBrandCatalogCurrencyProvider)
            bind<BrandPreviewLocales>().toInstance(fakeBrandPreviewLocales)
            bind<MoneyChanger>().toInstance(fakeMoneyChanger)
        }

        if (installFakeUserSessionLocationProvider) {
            bind<UserSessionLocationProvider>().to<FakeUserSessionLocationProvider>()
            install(object : ActionScopedProviderModule() {
                override fun configureProviders() {
                    bindProvider(
                        type = object : TypeLiteral<UserSessionLocation>() {},
                        providerType = ActionScopedUserSessionLocationProvider::class,
                    )
                }
            })
        }

        if (installFakeLayoutCompilerContext) {
            bind(object : TypeLiteral<ActionScoped<LayoutCompilerContext>>() {}).toInstance(fakeLayoutCompilerContext)
        }

        // We don't use prepack loader or product option inventory fetcher, so we use fake for them always
        bind<PrePackUtils.DataLoader>().toInstance(fakePrePackUtilsDataLoader)
        bind<ProductOptionAvailableInventoryFetcher>().toInstance(fakeProductOptionAvailableInventoryFetcher)

        multibind<AfterEachCallback>().to<ForTestsAutoCloser>()
    }

    private val fakeBrandCatalogCurrencyProvider = mockk<BrandCatalogCurrencyProvider> {
        every { this@mockk.get(any<Token<TokenType.BRAND>>()) } returns USD
    }

    private val fakeBrandPreviewLocales = mockk<BrandPreviewLocales> {
        every { this@mockk.hasPreviewPermission() } returns true
        every { this@mockk.isValidBrandPreviewing() } returns true
        every { this@mockk.maybeGetPreviewLocale() } returns null
    }

    private val fakeMoneyChanger = mockk<MoneyChanger> {
        every { this@mockk.convert(any<FaireMoney>(), any()) } answers { firstArg() }
    }

    private val fakePrePackUtilsDataLoader = mockk<PrePackUtils.DataLoader>()

    private val fakeProductOptionAvailableInventoryFetcher = mockk<ProductOptionAvailableInventoryFetcher>()

    private val fakeLayoutCompilerContext = mockk<ActionScoped<LayoutCompilerContext>> {
        every { this@mockk.get().requestId } returns "fake request id"
    }
}
