package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.address.GeoConstraints.CAN_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.carts.BrandDbSeeder
import com.faire.carts.CartItemDbSeeder
import com.faire.carts.CartsAppConfig
import com.faire.carts.CartsAppModule.Companion.CARTS_APP_NAME
import com.faire.carts.ProductDbSeeder
import com.faire.carts.RetailerDbSeeder
import com.faire.carts.replication.UpdateHasAvailableProductJobHandler
import com.faire.carts.v2.CartsCartProductLoader
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.cache.WireAdapter
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.CoreProductsPersistenceModule
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.iso3166.ISO3166Alpha3
import com.google.inject.Provides
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING
import kotlin.reflect.KClass

private const val CUSTOMIZATION_VALUE = "Monogram"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ItemCustomizationChargePricingTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<CartsAppConfig>(CARTS_APP_NAME, TESTING)
            install(ConfigModule.create(CARTS_APP_NAME, config))
            install(
                BaseFaireMiskTestModule(
                    serviceName = CARTS_APP_NAME,
                    webConfig = config.web,
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(CARTS_APP_NAME))
            install(
                object : AbstractEntitiesModule() {
                    override val entities: Set<KClass<out DbEntity>> = CartsEntitiesModule.entities

                    @Provides
                    @Singleton
                    fun providesDisplayableEntityFinders():
                        MutableSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>> {
                        return mutableSetOf()
                    }
                },
            )
            install(CoreProductsPersistenceModule)
            install(InventoryQuantityAdaptersModule)
            install(LocalizableStringReadModule)
            install(TestActionScopedCurrencyLocaleKeyModule())
            install(TestMoneyChangerModule)
            install(TestWireAdapterModule)

            bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
            bind<UpdateHasAvailableProductJobHandler>().toInstance(mockk(relaxed = true))
            bind<CartsCartProductLoader>().toInstance(mockk(relaxed = true))
        }
    }

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var productDbSeeder: ProductDbSeeder

    @Inject
    private lateinit var cartItemDbSeeder: CartItemDbSeeder

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var retailerDbSeeder: RetailerDbSeeder

    @Inject
    private lateinit var dbItemCustomizationFactory: DbItemCustomizationFactory

    @Inject
    private lateinit var itemCustomizationChargeRepricer: ItemCustomizationChargeRepricer

    @Test
    fun `prices a customization on a cart without a retailer in the brand's shop currency`() {
        val line = seedLine(
            charges = listOf(
                ProductCustomizationAdditionalCharge(USA_GEOCONSTRAINT, moneyOf(500, USD)),
                ProductCustomizationAdditionalCharge(CAN_GEOCONSTRAINT, moneyOf(700, CAD)),
            ),
        )
        brandDbSeeder.seedShopCurrency(line.brandToken, CAD, ISO3166Alpha3.CAN)

        transactor.callPrimary { session ->
            dbItemCustomizationFactory.createOrUpdate(
                session = session,
                token = Token.generate(),
                dbCartItem = CartItemQueries.findByToken(session, line.cartItemToken),
                productCustomization = ProductCustomizationQueries.findByToken(session, line.customizationToken)
                    .toCartProductCustomization(wireAdapter),
                itemCustomization = ItemCustomization(
                    productCustomizationToken = line.customizationToken.id,
                    type = CustomizationType.TEXT,
                    value_ = CUSTOMIZATION_VALUE,
                ),
                refreshContentHash = true,
            )
        }

        assertThat(storedCharge(line)).isEqualTo(moneyOf(700, CAD))
    }

    @Test
    fun `re-prices a stored customization charge for the retailer's country`() {
        val line = seedLine(
            charges = listOf(
                ProductCustomizationAdditionalCharge(USA_GEOCONSTRAINT, moneyOf(500, USD)),
                ProductCustomizationAdditionalCharge(CAN_GEOCONSTRAINT, moneyOf(700, CAD)),
            ),
        )
        saveCustomization(line, moneyOf(500, USD))

        repriceForRetailer(line, retailerDbSeeder.seed(Country.CAN, CAD))

        assertThat(storedCharge(line)).isEqualTo(moneyOf(700, CAD))
    }

    @Test
    fun `keeps a stored customization charge when there are no charge rows`() {
        val line = seedLine(charges = listOf())
        brandDbSeeder.seedShopCurrency(line.brandToken, USD, ISO3166Alpha3.USA)
        val originalCharge = moneyOf(400, EUR)
        saveCustomization(line, originalCharge)

        repriceForRetailer(line, retailerDbSeeder.seed(Country.CAN, CAD))

        assertThat(storedCharge(line)).isEqualTo(originalCharge)
    }

    @Test
    fun `re-prices a stored customization charge to an explicit zero for the retailer's country`() {
        val zeroCharge = moneyOf(0, CAD)
        val line = seedLine(
            charges = listOf(ProductCustomizationAdditionalCharge(CAN_GEOCONSTRAINT, zeroCharge)),
        )
        saveCustomization(line, moneyOf(400, EUR))

        repriceForRetailer(line, retailerDbSeeder.seed(Country.CAN, CAD))

        assertThat(storedCharge(line)).isEqualTo(zeroCharge)
    }

    @Test
    fun `keeps a stored customization charge when nothing is priced for the retailer's country`() {
        val line = seedLine(
            charges = listOf(ProductCustomizationAdditionalCharge(CAN_GEOCONSTRAINT, moneyOf(700, CAD))),
        )
        saveCustomization(line, moneyOf(400, EUR))

        repriceForRetailer(line, retailerDbSeeder.seed(Country.GBR, GBP))

        assertThat(storedCharge(line)).isEqualTo(moneyOf(400, EUR))
    }

    @Test
    fun `keeps a stored customization charge when the retailer is not replicated`() {
        val line = seedLine(
            charges = listOf(ProductCustomizationAdditionalCharge(CAN_GEOCONSTRAINT, moneyOf(700, CAD))),
        )
        saveCustomization(line, moneyOf(400, EUR))

        repriceForRetailer(line, Token.generate())

        assertThat(storedCharge(line)).isEqualTo(moneyOf(400, EUR))
    }

    private fun seedLine(charges: List<ProductCustomizationAdditionalCharge>): SeededLine {
        val brandToken = Token.generate<BRAND>()
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productToken = productDbSeeder.seed(
            brandToken = brandToken,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 1L,
                    additionalCharges = charges,
                    active = true,
                ),
            ),
        )
        val cartToken = Token.generate<CART>()
        transactor.callPrimary { session ->
            DbCart.create(session, retailerToken = null, now = clock.currentDateTime(), cartToken = cartToken)
        }
        val cartItemToken = cartItemDbSeeder.seed(
            cartToken = cartToken,
            productToken = productToken,
            quantity = 1L,
            brandToken = brandToken,
        )
        return SeededLine(brandToken, cartToken, cartItemToken, customizationToken)
    }

    private fun saveCustomization(line: SeededLine, charge: FaireMoney) {
        transactor.callPrimary { session ->
            val dbCartItem = CartItemQueries.findByToken(session, line.cartItemToken)
            session.save(
                DbItemCustomization().apply {
                    token = Token.generate()
                    cartItem = dbCartItem
                    cart = dbCartItem.cart
                    productCustomizationToken = line.customizationToken
                    type = CustomizationType.TEXT
                    value = CUSTOMIZATION_VALUE
                    additionalChargeAmountCents = charge.amountCents!!
                    currency = CurrencyUnit.of(charge.currency!!)
                },
            )
        }
    }

    private fun repriceForRetailer(line: SeededLine, retailerToken: Token<RETAILER>) {
        transactor.callPrimary { session ->
            itemCustomizationChargeRepricer.repriceForRetailer(
                session = session,
                dbCart = CartQueries.findByToken(session, line.cartToken),
                retailerToken = retailerToken,
            )
        }
    }

    private fun storedCharge(line: SeededLine): FaireMoney? = transactor.callPrimaryReadOnly { session ->
        ItemCustomizationQueries.findWiredByCartItemTokens(session, listOf(line.cartItemToken))
            .getValue(line.cartItemToken)
            .single()
            .additionalCharge
    }

    private data class SeededLine(
        val brandToken: Token<BRAND>,
        val cartToken: Token<CART>,
        val cartItemToken: Token<CART_ITEM>,
        val customizationToken: Token<PRODUCT_CUSTOMIZATION>,
    )
}
