package com.faire.catalogs.localization

import com.faire.address.Country
import com.faire.brand.updateBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.proto.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.languages.Language
import com.faire.testing.OpenForTesting
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsCurrencyLocaleKeyProviderTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `currency locale key is returned for a brand`() {
        val originalEvent = brandBuilderProvider.get()
            .setInferredShipsFrom(Country.AGO)
            .setShipsFrom(Country.CAN)
            .build()

        val brandUserTester = brandUserTesterFactory.signUp(originalEvent)

        transactor.callPrimaryReadOnly { session ->
            with(BrandQueries.findByToken(session, originalEvent.token)) {
                assertThat(basedIn).isNull()
                assertThat(shipsFrom).isEqualTo(Country.CAN)
                assertThat(inferredShipsFrom).isEqualTo(Country.AGO)
            }
        }

        assertThat(brandUserTester.action<CheckCurrencyLocaleKey>().check())
            .isEqualTo(LocaleKey(ISO3166Alpha3.AGO, Language.ENG))

        serviceEventFixture.updateBrand(originalEvent.token) { event ->
            event.copy(
                basedInCountry = Country.USA,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            with(BrandQueries.findByToken(session, originalEvent.token)) {
                assertThat(basedIn).isEqualTo(Country.USA)
                assertThat(shipsFrom).isEqualTo(Country.CAN)
                assertThat(inferredShipsFrom).isEqualTo(Country.AGO)
            }
        }

        assertThat(brandUserTester.action<CheckCurrencyLocaleKey>().check())
            .isEqualTo(LocaleKey(ISO3166Alpha3.USA, Language.ENG))
    }

    @Test
    fun `non-brand callers fall back to the default currency locale key instead of failing`() {
        val retailerUserTester = retailerUserTesterFactory.signUp()

        assertThat(retailerUserTester.action<CheckCurrencyLocaleKey>().check())
            .isEqualTo(LocaleKey(ISO3166Alpha3.USA, Language.ENG))
    }

    /** Small test action to validate that we correctly check catalogs currency locale key */
    @Singleton
    @TagProductArea(ProductArea.TEST)
    @OpenForTesting
    class CheckCurrencyLocaleKey @Inject internal constructor(
        @CurrentUser private val currencyLocaleKey: ActionScoped<CurrencyLocaleKey>,
    ) : WebAction {
        @Get("/test/check_currency_locale_key")
        @ResponseContentType(MediaTypes.APPLICATION_JSON)
        fun check(): LocaleKey {
            val currencyLocaleKey = currencyLocaleKey.get()
            return LocaleKey(
                country = currencyLocaleKey.country.iso3166alpha3,
                language = currencyLocaleKey.language,
            )
        }
    }
}
