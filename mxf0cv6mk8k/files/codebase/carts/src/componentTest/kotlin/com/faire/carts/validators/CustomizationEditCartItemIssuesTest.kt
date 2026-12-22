package com.faire.carts.validators

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.carts.CartItemDbSeeder
import com.faire.carts.CartItemGroupKeyFactory
import com.faire.carts.CartsAppConfig
import com.faire.carts.CartsAppModule.Companion.CARTS_APP_NAME
import com.faire.carts.ProductDbSeeder
import com.faire.carts.answeredContentHashes
import com.faire.carts.issues.loadStockPriceDataForValidation
import com.faire.carts.issues.toCartItemsForValidationOptimized
import com.faire.carts.persistence.BrandQueries.BrandDataForCartItemIssuesValidation
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartsEntitiesModule
import com.faire.carts.persistence.DbCart
import com.faire.carts.persistence.DbItemCustomization
import com.faire.carts.persistence.ItemCustomizationQueries
import com.faire.carts.persistence.ProductOptionQueries.ProductOptionDataForCartItemIssuesValidation
import com.faire.carts.persistence.ProductQueries
import com.faire.carts.replication.UpdateHasAvailableProductJobHandler
import com.faire.carts.v2.CartsCartProductLoader
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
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
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.google.inject.Provides
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING
import kotlin.reflect.KClass

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CustomizationEditCartItemIssuesTest {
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
            bind<CurrencyLocaleKeyLoader>().to<CartsCurrencyLocaleKeyLoader>()
            bind<UpdateHasAvailableProductJobHandler>().toInstance(mockk(relaxed = true))
            bind<CartsCartProductLoader>().toInstance(mockk(relaxed = true))
        }
    }

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var productDbSeeder: ProductDbSeeder

    @Inject
    private lateinit var cartItemDbSeeder: CartItemDbSeeder

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var cartItemGroupKeyFactory: CartItemGroupKeyFactory

    @Inject
    private lateinit var inactiveCustomizationCartItemValidator: InactiveCustomizationCartItemValidator

    @Inject
    private lateinit var staleCustomizationValueCartItemValidator: StaleCustomizationValueCartItemValidator

    @Test
    fun `answer becomes stale when the brand edits the question`() {
        val answeredQuestion = question(Token.generate(), contentHash = "v1:before")
        val answeredCartItem = seedAnsweredCartItem(listOf(answeredQuestion))

        republish(answeredCartItem, listOf(answeredQuestion.copy(contentHash = "v1:after")))

        assertThat(staleCustomizationValueCartItemValidator.match(loadCartItem(answeredCartItem), retailer = null))
            .isTrue()
    }

    @Test
    fun `answer stays valid when the brand only reorders the question`() {
        val firstQuestion = question(Token.generate(), contentHash = "v1:first", orderIndex = 0)
        val secondQuestion = question(Token.generate(), contentHash = "v1:second", orderIndex = 1)
        val answeredCartItem = seedAnsweredCartItem(listOf(firstQuestion, secondQuestion))

        republish(answeredCartItem, listOf(firstQuestion.copy(orderIndex = 1), secondQuestion.copy(orderIndex = 0)))

        assertThat(staleCustomizationValueCartItemValidator.match(loadCartItem(answeredCartItem), retailer = null))
            .isFalse()
    }

    @Test
    fun `item with one answer is flagged when the brand deletes the question`() {
        val answeredQuestion = question(Token.generate())
        val answeredCartItem = seedAnsweredCartItem(listOf(answeredQuestion))

        republish(answeredCartItem, listOf(answeredQuestion.copy(active = false)))

        assertThat(inactiveCustomizationCartItemValidator.match(loadCartItem(answeredCartItem), retailer = null))
            .isTrue()
    }

    @Test
    fun `item with two answers is flagged when the brand deletes one of the questions`() {
        val keptQuestion = question(Token.generate(), orderIndex = 0)
        val deletedQuestion = question(Token.generate(), orderIndex = 1)
        val answeredCartItem = seedAnsweredCartItem(listOf(keptQuestion, deletedQuestion))

        republish(answeredCartItem, listOf(keptQuestion, deletedQuestion.copy(active = false)))

        assertThat(inactiveCustomizationCartItemValidator.match(loadCartItem(answeredCartItem), retailer = null))
            .isTrue()
    }

    @Test
    fun `item is not flagged while every answered question is active`() {
        val answeredCartItem = seedAnsweredCartItem(
            listOf(
                question(Token.generate(), orderIndex = 0),
                question(Token.generate(), orderIndex = 1),
            ),
        )

        assertThat(inactiveCustomizationCartItemValidator.match(loadCartItem(answeredCartItem), retailer = null))
            .isFalse()
    }

    private data class AnsweredCartItem(
        val cartToken: Token<CART>,
        val brandToken: Token<BRAND>,
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
    )

    private fun question(
        token: Token<PRODUCT_CUSTOMIZATION>,
        contentHash: String? = null,
        orderIndex: Int = 0,
    ): ProductEvent.Customization = ProductEvent.Customization(
        token = token,
        type = CustomizationType.TEXT,
        required = true,
        minOrderQuantity = 1L,
        additionalCharges = listOf(
            ProductCustomizationAdditionalCharge(
                geoConstraint = USA_GEOCONSTRAINT,
                additionalCharge = moneyOf(0, USD),
            ),
        ),
        active = true,
        orderIndex = orderIndex,
        contentHash = contentHash,
    )

    private fun seedAnsweredCartItem(questions: List<ProductEvent.Customization>): AnsweredCartItem {
        val brandToken = Token.generate<BRAND>()
        val productToken = productDbSeeder.seed(brandToken = brandToken, customizations = questions)
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val cartToken = Token.generate<CART>()
        transactor.callPrimary { session ->
            DbCart.create(session, retailerToken = null, now = clock.currentDateTime(), cartToken = cartToken)
        }
        val cartItemToken = cartItemDbSeeder.seed(
            cartToken = cartToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = 1L,
            brandToken = brandToken,
        )
        transactor.callPrimary { session ->
            val dbCartItem = CartItemQueries.findByToken(session, cartItemToken)
            for (question in questions) {
                session.save(
                    DbItemCustomization().apply {
                        token = Token.generate()
                        cartItem = dbCartItem
                        cart = dbCartItem.cart
                        productCustomizationToken = question.token
                        productCustomizationContentHash = question.contentHash
                        type = CustomizationType.TEXT
                        value = "Answer for ${question.token.id}"
                        currency = USD
                    },
                )
            }
        }
        return AnsweredCartItem(
            cartToken = cartToken,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
        )
    }

    private fun republish(answeredCartItem: AnsweredCartItem, questions: List<ProductEvent.Customization>) {
        productDbSeeder.seed(
            brandToken = answeredCartItem.brandToken,
            customizations = questions,
            productToken = answeredCartItem.productToken,
            version = 1L,
        )
    }

    private fun loadCartItem(answeredCartItem: AnsweredCartItem): CartItemForValidation {
        return transactor.callPrimaryReadOnly { session ->
            val cartItemData = CartItemQueries.getCartItemsDataForValidation(
                session = session,
                cartToken = answeredCartItem.cartToken,
                brandTokens = setOf(answeredCartItem.brandToken),
                includeSavedForLater = true,
            )
            val itemCustomizationDataByCartItemToken = ItemCustomizationQueries.findDataByCartItemTokens(
                session,
                cartItemData.map { it.token },
            )

            cartItemData.toCartItemsForValidationOptimized(
                session = session,
                stockPriceData = cartItemData.loadStockPriceDataForValidation(session),
                wireAdapter = wireAdapter,
                cartItemGroupKeyFactory = cartItemGroupKeyFactory,
                retailerToken = Token.generate(),
                brandsByToken = mapOf(
                    answeredCartItem.brandToken to BrandDataForCartItemIssuesValidation(
                        token = answeredCartItem.brandToken,
                        active = true,
                        shipsFrom = null,
                        shippingAddressCountry = null,
                        basedIn = null,
                    ),
                ),
                productsByToken = ProductQueries
                    .getProductsDataForCartItemIssuesValidation(session, setOf(answeredCartItem.productToken))
                    .associateBy { it.token },
                productOptionsByToken = mapOf(
                    answeredCartItem.productOptionToken to ProductOptionDataForCartItemIssuesValidation(
                        token = answeredCartItem.productOptionToken,
                        brandToken = answeredCartItem.brandToken,
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        state = Product.State.FOR_SALE,
                        orderabilityType = null,
                        hasTesters = false,
                    ),
                ),
                itemCustomizationsByCartItemToken = itemCustomizationDataByCartItemToken.mapValues { (_, answers) ->
                    answers.map { it.toItemCustomization() }
                },
                answeredCustomizationContentHashesByCartItemToken = itemCustomizationDataByCartItemToken
                    .mapValues { (_, answers) -> answers.answeredContentHashes() },
            ).single()
        }
    }
}
