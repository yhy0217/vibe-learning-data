package com.faire.carts

import com.faire.carts.CartsAppModule.Companion.CARTS_APP_NAME
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartsEntitiesModule
import com.faire.carts.replication.UpdateHasAvailableProductJobHandler
import com.faire.carts.v2.CartsCartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.CoreProductsPersistenceModule
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.google.inject.Provides
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING
import kotlin.reflect.KClass

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GroupedCartItemSelectionCalculatorTest {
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
            install(TestWireAdapterModule)

            // GroupedCartItemSelectionCalculator's code paths never call through these; they only exist to satisfy
            // ProductEventConsumer's and CartItemGroupKeyFactory's constructors.
            bind<UpdateHasAvailableProductJobHandler>().toInstance(mockk(relaxed = true))
            bind<CartsCartProductLoader>().toInstance(mockk(relaxed = true))
        }
    }

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var cartItemDbSeeder: CartItemDbSeeder

    @Inject
    private lateinit var productDbSeeder: ProductDbSeeder

    @Inject
    private lateinit var productOptionLocalizedVariationFieldsDbSeeder: ProductOptionLocalizedVariationFieldsDbSeeder

    @Inject
    private lateinit var groupedCartItemSelectionCalculator: GroupedCartItemSelectionCalculator

    @Test
    fun `can find sibling items of a prepack for existing item`() {
        val cartToken = Token.generate<CART>()
        val prepackToken = Token.generate<PREPACK>()
        val itemS = cartItemDbSeeder.seed(cartToken = cartToken, productCollectionToken = prepackToken)
        val itemM = cartItemDbSeeder.seed(cartToken = cartToken, productCollectionToken = prepackToken)

        val siblingTokens = transactor.callPrimary { session ->
            val candidateRows = CartItemQueries.getItemsByProductCollectionToken(session, cartToken, listOf(prepackToken))
            val groups = groupedCartItemSelectionCalculator.groupsOf(session, candidateRows)
            val row = candidateRows.single { it.token == itemS }

            groups.of(session, row).map { it.token }
        }

        assertThat(siblingTokens).containsExactly(itemM)
    }

    @Test
    fun `can find sibling items of an open-sizing style for existing item`() {
        val cartToken = Token.generate<CART>()
        val productToken = productDbSeeder.seedOpenSizingProduct()
        val optionS = Token.generate<PRODUCT_OPTION>()
        val optionM = Token.generate<PRODUCT_OPTION>()
        productOptionLocalizedVariationFieldsDbSeeder.seed(optionS, styleName = "Red", styleGroupName = "S")
        productOptionLocalizedVariationFieldsDbSeeder.seed(optionM, styleName = "Red", styleGroupName = "M")
        val itemS = cartItemDbSeeder.seed(cartToken = cartToken, productToken = productToken, productOptionToken = optionS)
        cartItemDbSeeder.seed(cartToken = cartToken, productToken = productToken, productOptionToken = optionM)

        val siblingOptionTokens = transactor.callPrimary { session ->
            val candidateRows = CartItemQueries.getItemsByProductToken(session, cartToken, listOf(productToken))
            val groups = groupedCartItemSelectionCalculator.groupsOf(session, candidateRows)
            val row = candidateRows.single { it.token == itemS }

            groups.of(session, row).map { it.productOptionToken }
        }

        assertThat(siblingOptionTokens).containsExactly(optionM)
    }

    @Test
    fun `finds no sibling items for a regular cart item`() {
        val cartToken = Token.generate<CART>()
        val productToken = productDbSeeder.seedRegularProduct()
        val itemToken = cartItemDbSeeder.seed(cartToken = cartToken, productToken = productToken)

        val siblingTokens = transactor.callPrimary { session ->
            val candidateRows = CartItemQueries.getItemsByProductToken(session, cartToken, listOf(productToken))
            val groups = groupedCartItemSelectionCalculator.groupsOf(session, candidateRows)
            val row = candidateRows.single { it.token == itemToken }

            groups.of(session, row).map { it.token }
        }

        assertThat(siblingTokens).isEmpty()
    }

    @Test
    fun `can find sibling items of an open-sizing style for new item`() {
        val cartToken = Token.generate<CART>()
        val brandToken = Token.generate<BRAND>()
        val productToken = productDbSeeder.seedOpenSizingProduct(brandToken = brandToken)
        val optionS = Token.generate<PRODUCT_OPTION>()
        val optionM = Token.generate<PRODUCT_OPTION>()
        productOptionLocalizedVariationFieldsDbSeeder.seed(optionS, styleName = "Red", styleGroupName = "S")
        productOptionLocalizedVariationFieldsDbSeeder.seed(optionM, styleName = "Red", styleGroupName = "M")
        cartItemDbSeeder.seed(cartToken = cartToken, productToken = productToken, productOptionToken = optionS)

        val newItem = UpdateRequestCartItem(productOptionToken = optionM, quantity = 1L)
        val productOptions = mapOf(
            optionM to CartProductOptionForCartUpdateFixture.create(
                token = optionM,
                productToken = productToken,
                brandToken = brandToken,
            ),
        )
        val products = mapOf(
            productToken to CartProductForCartUpdateFixture.create(
                token = productToken,
                brandToken = brandToken,
                isOpenSizing = true,
            ),
        )

        val siblingOptionTokens = transactor.callPrimary { session ->
            val candidateRows = CartItemQueries.getItemsByProductToken(session, cartToken, listOf(productToken))
            val groups = groupedCartItemSelectionCalculator.groupsOf(
                session = session,
                candidateRows = candidateRows,
                newlyAddedProductOptionTokens = setOf(optionM),
            )

            groups.of(session, newItem, productOptions, products).map { it.productOptionToken }
        }

        assertThat(siblingOptionTokens).containsExactly(optionS)
    }

    @Test
    fun `new item without a persisted style name falls back to its English style name`() {
        val cartToken = Token.generate<CART>()
        val brandToken = Token.generate<BRAND>()
        val productToken = productDbSeeder.seedOpenSizingProduct(brandToken = brandToken)
        val optionS = Token.generate<PRODUCT_OPTION>()
        val optionM = Token.generate<PRODUCT_OPTION>()
        // optionS has a persisted style name row (already replicated); optionM does not, as if it were just added
        // and its row in product_option_localized_variation_fields hasn't replicated to carts yet. Without an
        // English style name fallback, optionM's style key would resolve to null, fail to match optionS's group,
        // and default to selected = true.
        productOptionLocalizedVariationFieldsDbSeeder.seed(optionS, styleName = "Red", styleGroupName = "S")
        cartItemDbSeeder.seed(cartToken = cartToken, productToken = productToken, productOptionToken = optionS)

        val newItem = UpdateRequestCartItem(productOptionToken = optionM, quantity = 1L)
        val productOptions = mapOf(
            optionM to CartProductOptionForCartUpdateFixture.create(
                token = optionM,
                productToken = productToken,
                brandToken = brandToken,
                englishStyleName = "Red",
            ),
        )
        val products = mapOf(
            productToken to CartProductForCartUpdateFixture.create(
                token = productToken,
                brandToken = brandToken,
                isOpenSizing = true,
            ),
        )

        val siblingOptionTokens = transactor.callPrimary { session ->
            val candidateRows = CartItemQueries.getItemsByProductToken(session, cartToken, listOf(productToken))
            val groups = groupedCartItemSelectionCalculator.groupsOf(
                session = session,
                candidateRows = candidateRows,
                productOptionTokenToProductOptions = productOptions,
                newlyAddedProductOptionTokens = setOf(optionM),
            )

            groups.of(session, newItem, productOptions, products).map { it.productOptionToken }
        }

        assertThat(siblingOptionTokens).containsExactly(optionS)
    }

    @Test
    fun `can find sibling items of a prepack for new item`() {
        val cartToken = Token.generate<CART>()
        val prepackToken = Token.generate<PREPACK>()
        val existingItem = cartItemDbSeeder.seed(cartToken = cartToken, productCollectionToken = prepackToken)

        val newItem = UpdateRequestCartItem(
            productOptionToken = Token.generate(),
            productCollectionToken = prepackToken,
            quantity = 1L,
        )

        val siblingTokens = transactor.callPrimary { session ->
            val candidateRows = CartItemQueries.getItemsByProductCollectionToken(session, cartToken, listOf(prepackToken))
            val groups = groupedCartItemSelectionCalculator.groupsOf(session, candidateRows)

            groups.of(session, newItem, productOptionTokenToProductOptions = mapOf(), productTokenToProducts = mapOf())
                .map { it.token }
        }

        assertThat(siblingTokens).containsExactly(existingItem)
    }
}
