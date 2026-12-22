package com.faire.layout.homepage.logged_out

import com.faire.address.Country
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.inject.seedMapEntry
import com.faire.core.localization.NoopLocalizationModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestUserSessionLocationModule
import com.faire.core.session.UserSessionLocation
import com.faire.core.session.useragent.UserAgent
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.data.provider.DataProviderTester
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.server_driven_ui_converters.components.BaseServerDrivenComponentConverter
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout.translator.NoOpLayoutStringTranslationChecker
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.TestLayoutElementEnricherModule
import com.faire.layout_compiler.UnimplementedLayoutCalculatorContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.layout_translator.RealLayoutElementTranslator
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.StateOrProvince
import com.faire.settings.DefaultSettingsModule
import com.faire.test.DefaultFaireTestModule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import misk.scope.ActionScoped

internal object LoggedOutHomepageCarouselTestModule : KAbstractModule() {
    override fun configure() {
        install(LayoutComponentTestModule())
        install(DefaultFaireTestModule())
        install(ActionScopedHttpServletRequestModule)
        install(ActionScopedRequestInformationModule)
        install(DefaultSettingsModule())
        install(FakeAmazonDynamoDbModule())
        install(FakeCaffeineProviderModule())
        install(NoopStringTranslatorModule)
        install(TestAmazonS3Module)
        install(TestUserSessionLocationModule)
        install(TestLayoutElementEnricherModule)
        install(NoopLocalizationModule(onlyBindLocaleKey = true))
        bindSet<RedisBackedDataProvider<*, *>> { }
        bind<Transactor>().toInstance(FakeTransactor)
        bind<LayoutElementTranslator>().to<RealLayoutElementTranslator>()
        bind<LayoutElementTranslator.LayoutStringTranslationChecker>()
            .toInstance(NoOpLayoutStringTranslationChecker)
        bind(object : TypeLiteral<ActionScoped<LayoutCalculatorContext>>() {})
            .toInstance(ActionScoped.of(UnimplementedLayoutCalculatorContext()))
        bindSet<BaseServerDrivenComponentConverter> { }
    }
}

internal abstract class LoggedOutHomepageCarouselComponentTestBase {
    @Inject
    protected lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    protected lateinit var dataProviderTester: DataProviderTester

    @Inject
    protected lateinit var topSellingHomepageProductImageDynamoProvider: TopSellingHomepageProductImageDynamoProvider

    protected fun seedDynamo(keyToImages: Map<Pair<String, Number>, TopSellingProductImage>) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = topSellingHomepageProductImageDynamoProvider,
            keyToValue = keyToImages,
        )
    }

    protected fun <T> withGeoCarouselSession(
        country: Country = Country.CAN,
        localeSubfolder: String = "en-ca",
        stateOrProvince: StateOrProvince? = StateOrProvince.CAN_ON,
        asRobot: Boolean = false,
        block: () -> T,
    ): T {
        val normalizedSubfolder = if (localeSubfolder.startsWith("/")) localeSubfolder else "/$localeSubfolder"
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            headers = mapOf(RequestInformation.FORWARDED_PATH_HEADER to normalizedSubfolder),
            userAgent = if (asRobot) UserAgent.from("GoogleBot") else null,
            otherSeedMapData = mapOf(
                seedMapEntry(
                    UserSessionLocation(
                        country = country,
                        stateOrProvince = stateOrProvince,
                    ),
                ),
            ),
            block = block,
        )
    }

    protected fun <T> withGlobalCarouselSession(
        country: Country = Country.USA,
        block: () -> T,
    ): T {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(seedMapEntry(UserSessionLocation(country = country))),
            block = block,
        )
    }

    protected fun GlobalLayoutRecommender.updateCarouselTokens(
        block: () -> Unit = {},
    ): LayoutElement? {
        block()
        val baseElement = recommend(UnimplementedLayoutCalculatorContext()).single()
        return updateOrRemoveElement(UnimplementedLayoutCompilerContext(), baseElement)
    }

    protected fun LayoutElement.productTokens(): List<String> = tokens
}
