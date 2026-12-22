package com.faire.carts.actions

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isGrpcInvalidArgumentContaining
import com.faire.api.isGrpcNotFound
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.ItemCustomizationQueries
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.proto.UpdateBrandInvoiceOrPurchaseOrderCartRequest
import com.faire.carts.proto.UpdateRequestCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandUserTester
import com.faire.carts.test.S2sGrpcCartsServiceClientFactory
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.moneyOf
import com.faire.core.session.CookieData
import com.faire.core.session.SessionCookieCodec
import com.faire.images.FakeInternalImageServiceApi
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.data.UserRole
import com.faire.retailers.internal_service.InternalImage
import com.faire.session.SessionsClient
import com.faire.session.UpsertUserSessionDataRequest
import com.faire.session.UserSessionData
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class UpdateBrandInvoiceOrPurchaseOrderCartActionTest {
    @MiskTestModule
    private val module = ReusableModules.combine(
        TestCartsAppModule(),
        FaireAuthModule(),
    )

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var createBrandInvoiceCartAction: CreateBrandInvoiceCartAction

    @Inject
    private lateinit var s2sGrpcClientFactory: S2sGrpcClientFactory

    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var sessionsClient: SessionsClient

    @Inject
    private lateinit var cookieCodec: SessionCookieCodec

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var internalImageServiceApi: FakeInternalImageServiceApi

    @Test
    fun `brand invoice cart items are stored in brand shop currency for non-USD brands`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand(
            shopCurrency = EUR,
            basedInCountry = Country.FRA,
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(15_00L, EUR),
                    retailPrice = moneyOf(30_00L, EUR),
                ),
            ),
        )
        val cartToken = Token.generate<CART>()

        createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailer.token.id,
                brandToken = brand.token.id,
                cartToken = cartToken.id,
            ),
        )
        testSetupHelper.createBrandInvoice(brand.token, retailer.token, cartToken)

        createGrpcCartsServiceClient("backend")
            .UpdateBrandInvoiceOrPurchaseOrderCart()
            .executeBlocking(
                UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                    token = cartToken.id,
                    items = listOf(
                        UpdateRequestCartItem(
                            productToken = product.token.id,
                            productOptionToken = productOption.token.id,
                            brandToken = brand.token.id,
                            quantity = 1,
                            savedForLater = false,
                        ),
                    ),
                    isForBrandInvoice = true,
                ),
            )

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, cartToken)
            }.uniqueResult()!!
            with(dbCartItem) {
                assertThat(currency).isEqualTo(EUR)
                assertThat(singleItemPrice).isEqualToEUR(15_00L)
            }
        }
    }

    @Test
    fun `brand can add an UNPUBLISHED product option to a brand invoice cart`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val product = testSetupHelper.publishProduct(brandToken = brand.token, lifecycleState = UNPUBLISHED)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            lifecycleState = UNPUBLISHED,
        )

        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = Token.generate<CART>().id,
            ),
        ).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailerUser.retailerToken, cartToken)

        val (_, itemToken) = brandUser.addToBrandInvoiceCart(
            cartToken = cartToken,
            product = product,
            productOption = productOption,
            isForBrandInvoice = true,
        )

        assertThat(itemToken).isNotBlank()
    }

    @Test
    fun `can be invoked by backend without a user session`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val cartToken = Token.generate<CART>()

        createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailer.token.id,
                brandToken = brand.token.id,
                cartToken = cartToken.id,
            ),
        )
        testSetupHelper.createBrandInvoice(brand.token, retailer.token, cartToken)

        val response = createGrpcCartsServiceClient("backend")
            .UpdateBrandInvoiceOrPurchaseOrderCart()
            .executeBlocking(
                UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                    token = cartToken.id,
                    items = listOf(
                        UpdateRequestCartItem(
                            productToken = product.token.id,
                            productOptionToken = productOption.token.id,
                            brandToken = brand.token.id,
                            quantity = 1,
                            savedForLater = false,
                        ),
                    ),
                    isForBrandInvoice = true,
                ),
            )

        assertThat(response.brandData).hasSize(1)
        assertThat(response.brandData.single().updatedItemTokens).hasSize(1)
    }

    @Test
    fun `backend brand invoice update rejects another brand's product`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()
        val otherBrand = testSetupHelper.createBrand()
        val otherProduct = testSetupHelper.publishProduct(brandToken = otherBrand.token)
        val otherProductOption = testSetupHelper.createProductOption(productToken = otherProduct.token)
        val cartToken = Token.generate<CART>()
        createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailer.token.id,
                brandToken = brand.token.id,
                cartToken = cartToken.id,
            ),
        )
        testSetupHelper.createBrandInvoice(brand.token, retailer.token, cartToken)

        assertThatThrownBy {
            createGrpcCartsServiceClient("backend")
                .UpdateBrandInvoiceOrPurchaseOrderCart()
                .executeBlocking(
                    UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                        token = cartToken.id,
                        items = listOf(
                            UpdateRequestCartItem(
                                productToken = otherProduct.token.id,
                                productOptionToken = otherProductOption.token.id,
                                brandToken = otherBrand.token.id,
                                quantity = 1,
                                savedForLater = false,
                            ),
                        ),
                        isForBrandInvoice = true,
                    ),
                )
        }.isGrpcInvalidArgumentContaining("brands already on the cart")
    }

    @Test
    fun `backend brand invoice update accepts an IMAGE customization the brand uploaded`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        testSetupHelper.createAccountUser(
            token = Token.generate<ACCOUNT_USER>(),
            brandToken = brand.token,
            userToken = brandUser.userToken,
        )
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.IMAGE,
                    required = false,
                    minOrderQuantity = 1,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(USA_GEOCONSTRAINT, moneyOf(0, USD)),
                    ),
                    active = true,
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val fileToken = Token.generate<IMAGE>()
        internalImageServiceApi.images[fileToken] = InternalImage(
            token = fileToken.id,
            version = 0,
            url = "https://cdn.faire.com/images/${fileToken.id}.png",
            ownerUserToken = brandUser.userToken.id,
        )
        val cartToken = Token.generate<CART>()
        createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailer.token.id,
                brandToken = brand.token.id,
                cartToken = cartToken.id,
            ),
        )
        testSetupHelper.createBrandInvoice(brand.token, retailer.token, cartToken)

        val response = createGrpcCartsServiceClient("backend")
            .UpdateBrandInvoiceOrPurchaseOrderCart()
            .executeBlocking(
                UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                    token = cartToken.id,
                    items = listOf(
                        UpdateRequestCartItem(
                            productToken = product.token.id,
                            productOptionToken = productOption.token.id,
                            brandToken = brand.token.id,
                            quantity = 1,
                            savedForLater = false,
                            customizations = listOf(
                                ItemCustomization(
                                    productCustomizationToken = customizationToken.id,
                                    type = CustomizationType.IMAGE,
                                    value_ = "",
                                    fileToken = fileToken.id,
                                ),
                            ),
                        ),
                    ),
                    isForBrandInvoice = true,
                ),
            )

        val cartItemToken = response.brandData.single().updatedItemTokens.single().toToken<CART_ITEM>()
        transactor.callPrimaryReadOnly { session ->
            val customizations = ItemCustomizationQueries.findWiredByCartItemTokens(session, listOf(cartItemToken))
            assertThat(customizations[cartItemToken])
                .singleElement()
                .extracting { it.fileToken }
                .isEqualTo(fileToken.id)
        }
    }

    @Test
    fun `token-only update retains customizations and updates quantity`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val customizationAdditionalCharges = listOf(
            ProductCustomizationAdditionalCharge(USA_GEOCONSTRAINT, moneyOf(0, USD)),
        )
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 1,
                    additionalCharges = customizationAdditionalCharges,
                    active = true,
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val customizationValue = "Monogram ABC"
        val itemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.TEXT,
            value_ = customizationValue,
        )

        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = Token.generate<CART>().id,
            ),
        ).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailerUser.retailerToken, cartToken)

        val (_, cartItemToken) = brandUser.addToBrandInvoiceCart(
            cartToken = cartToken,
            product = product,
            productOption = productOption,
            quantity = 2,
            customizations = listOf(itemCustomization),
            isForBrandInvoice = true,
        )

        val response = createGrpcCartsServiceClient("backend")
            .UpdateBrandInvoiceOrPurchaseOrderCart()
            .executeBlocking(
                UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                    token = cartToken.id,
                    items = listOf(
                        UpdateRequestCartItem(
                            token = cartItemToken,
                            quantity = 5,
                            savedForLater = false,
                        ),
                    ),
                    isForBrandInvoice = true,
                ),
            )

        assertThat(response.brandData).hasSize(1)
        assertThat(response.brandData.single().updatedItemTokens).containsExactly(cartItemToken)

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, cartItemToken.toToken<CART_ITEM>())
            }.uniqueResult()!!
            assertThat(dbCartItem.quantity).isEqualTo(5)

            val customizations = ItemCustomizationQueries.findWiredByCartItemTokens(
                session,
                listOf(cartItemToken.toToken()),
            )
            assertThat(customizations[cartItemToken.toToken<CART_ITEM>()])
                .singleElement()
                .extracting { it.value_ }
                .isEqualTo(customizationValue)
        }
    }

    @Test
    fun `update with the stored identity retains customizations and updates quantity`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 1,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(USA_GEOCONSTRAINT, moneyOf(0, USD)),
                    ),
                    active = true,
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val customizationValue = "Monogram ABC"

        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = Token.generate<CART>().id,
            ),
        ).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailerUser.retailerToken, cartToken)

        val (_, cartItemToken) = brandUser.addToBrandInvoiceCart(
            cartToken = cartToken,
            product = product,
            productOption = productOption,
            quantity = 2,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = customizationToken.id,
                    type = CustomizationType.TEXT,
                    value_ = customizationValue,
                ),
            ),
            isForBrandInvoice = true,
        )

        // The identity is supplied and equal to the stored line, so this is still the same line.
        createGrpcCartsServiceClient("backend")
            .UpdateBrandInvoiceOrPurchaseOrderCart()
            .executeBlocking(
                UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                    token = cartToken.id,
                    items = listOf(
                        UpdateRequestCartItem(
                            token = cartItemToken,
                            productToken = product.token.id,
                            productOptionToken = productOption.token.id,
                            brandToken = brand.token.id,
                            quantity = 5,
                            savedForLater = false,
                        ),
                    ),
                    isForBrandInvoice = true,
                ),
            )

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, cartItemToken.toToken<CART_ITEM>())
            }.uniqueResult()!!
            assertThat(dbCartItem.quantity).isEqualTo(5)

            val customizations = ItemCustomizationQueries.findWiredByCartItemTokens(
                session,
                listOf(cartItemToken.toToken()),
            )
            assertThat(customizations[cartItemToken.toToken<CART_ITEM>()])
                .singleElement()
                .extracting { it.value_ }
                .isEqualTo(customizationValue)
        }
    }

    @Test
    fun `update with a different product option swaps the line and drops stored customizations`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 1,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(USA_GEOCONSTRAINT, moneyOf(0, USD)),
                    ),
                    active = true,
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val swappedToProductOption = testSetupHelper.createProductOption(productToken = product.token)

        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = Token.generate<CART>().id,
            ),
        ).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailerUser.retailerToken, cartToken)

        val (_, cartItemToken) = brandUser.addToBrandInvoiceCart(
            cartToken = cartToken,
            product = product,
            productOption = productOption,
            quantity = 2,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = customizationToken.id,
                    type = CustomizationType.TEXT,
                    value_ = "Monogram ABC",
                ),
            ),
            isForBrandInvoice = true,
        )

        // A different productOptionToken on an existing line is a variant swap, not a quantity-only update.
        createGrpcCartsServiceClient("backend")
            .UpdateBrandInvoiceOrPurchaseOrderCart()
            .executeBlocking(
                UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                    token = cartToken.id,
                    items = listOf(
                        UpdateRequestCartItem(
                            token = cartItemToken,
                            productToken = product.token.id,
                            productOptionToken = swappedToProductOption.token.id,
                            brandToken = brand.token.id,
                            quantity = 3,
                            savedForLater = false,
                        ),
                    ),
                    isForBrandInvoice = true,
                ),
            )

        transactor.callPrimaryReadOnly { session ->
            val cartItemsByOption = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, cartToken)
                addEq(cartItems.hasPositiveQuantity, true)
            }.list().associateBy { it.productOptionToken }

            // The swap is honoured as its own line rather than being collapsed onto the stored option.
            assertThat(cartItemsByOption.keys)
                .containsExactlyInAnyOrder(productOption.token, swappedToProductOption.token)

            val swappedItem = cartItemsByOption.getValue(swappedToProductOption.token)
            assertThat(swappedItem.quantity).isEqualTo(3)
            assertThat(swappedItem.token.id).isNotEqualTo(cartItemToken)

            val customizations = ItemCustomizationQueries.findWiredByCartItemTokens(
                session,
                listOf(swappedItem.token, cartItemToken.toToken()),
            )
            // The stored customizations stay on the line that owns them and are not carried onto the swap.
            assertThat(customizations[swappedItem.token]).isNullOrEmpty()
            assertThat(customizations[cartItemToken.toToken<CART_ITEM>()])
                .singleElement()
                .extracting { it.value_ }
                .isEqualTo("Monogram ABC")
        }
    }

    @Test
    fun `update supplying only a brand token resolves the stored option`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = Token.generate<CART>().id,
            ),
        ).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailerUser.retailerToken, cartToken)

        val (_, cartItemToken) = brandUser.addToBrandInvoiceCart(
            cartToken = cartToken,
            product = product,
            productOption = productOption,
            quantity = 2,
            isForBrandInvoice = true,
        )

        // brandToken is supplied but productOptionToken is not, so the option is only knowable from the stored line;
        // this is the shape that must still reach the cart-item-scoped replication pre-check.
        createGrpcCartsServiceClient("backend")
            .UpdateBrandInvoiceOrPurchaseOrderCart()
            .executeBlocking(
                UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                    token = cartToken.id,
                    items = listOf(
                        UpdateRequestCartItem(
                            token = cartItemToken,
                            brandToken = brand.token.id,
                            quantity = 4,
                            savedForLater = false,
                        ),
                    ),
                    isForBrandInvoice = true,
                ),
            )

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, cartItemToken.toToken<CART_ITEM>())
            }.uniqueResult()!!
            assertThat(dbCartItem.quantity).isEqualTo(4)
            assertThat(dbCartItem.productOptionToken).isEqualTo(productOption.token)
        }
    }

    @Test
    fun `mixed batch token-only update and new customized line succeeds`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val customizationAdditionalCharges = listOf(
            ProductCustomizationAdditionalCharge(USA_GEOCONSTRAINT, moneyOf(0, USD)),
        )
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 1,
                    additionalCharges = customizationAdditionalCharges,
                    active = true,
                ),
            ),
        )
        val existingProductOption = testSetupHelper.createProductOption(productToken = product.token)
        val newProductOption = testSetupHelper.createProductOption(productToken = product.token)
        val existingCustomizationValue = "Existing monogram"
        val newCustomizationValue = "New monogram"
        val existingItemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.TEXT,
            value_ = existingCustomizationValue,
        )
        val newItemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.TEXT,
            value_ = newCustomizationValue,
        )

        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = Token.generate<CART>().id,
            ),
        ).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailerUser.retailerToken, cartToken)

        val (_, existingCartItemToken) = brandUser.addToBrandInvoiceCart(
            cartToken = cartToken,
            product = product,
            productOption = existingProductOption,
            quantity = 2,
            customizations = listOf(existingItemCustomization),
            isForBrandInvoice = true,
        )

        val response = createGrpcCartsServiceClient("backend")
            .UpdateBrandInvoiceOrPurchaseOrderCart()
            .executeBlocking(
                UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                    token = cartToken.id,
                    items = listOf(
                        UpdateRequestCartItem(
                            token = existingCartItemToken,
                            quantity = 4,
                            savedForLater = false,
                        ),
                        UpdateRequestCartItem(
                            productToken = product.token.id,
                            productOptionToken = newProductOption.token.id,
                            brandToken = brand.token.id,
                            quantity = 3,
                            customizations = listOf(newItemCustomization),
                            savedForLater = false,
                        ),
                    ),
                    isForBrandInvoice = true,
                ),
            )

        assertThat(response.brandData).hasSize(1)
        assertThat(response.brandData.single().updatedItemTokens).hasSize(2)

        transactor.callPrimaryReadOnly { session ->
            val existingCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, existingCartItemToken.toToken<CART_ITEM>())
            }.uniqueResult()!!
            assertThat(existingCartItem.quantity).isEqualTo(4)

            val existingCustomizations = ItemCustomizationQueries.findWiredByCartItemTokens(
                session,
                listOf(existingCartItemToken.toToken()),
            )
            assertThat(existingCustomizations[existingCartItemToken.toToken<CART_ITEM>()])
                .singleElement()
                .extracting { it.value_ }
                .isEqualTo(existingCustomizationValue)

            val newCartItemToken = response.brandData.single().updatedItemTokens
                .single { it != existingCartItemToken }
                .toToken<CART_ITEM>()
            val newCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, newCartItemToken)
            }.uniqueResult()!!
            assertThat(newCartItem.quantity).isEqualTo(3)

            val newCustomizations = ItemCustomizationQueries.findWiredByCartItemTokens(
                session,
                listOf(newCartItemToken),
            )
            assertThat(newCustomizations[newCartItemToken])
                .singleElement()
                .extracting { it.value_ }
                .isEqualTo(newCustomizationValue)
        }
    }

    @Test
    fun `token-only update rejects cart item token from a different cart`() {
        val retailerUser = retailerUserTesterFactory.create()
        val otherRetailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val customizationAdditionalCharges = listOf(
            ProductCustomizationAdditionalCharge(USA_GEOCONSTRAINT, moneyOf(0, USD)),
        )
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 1,
                    additionalCharges = customizationAdditionalCharges,
                    active = true,
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val itemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.TEXT,
            value_ = "Foreign cart monogram",
        )

        val sourceCartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = Token.generate<CART>().id,
            ),
        ).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailerUser.retailerToken, sourceCartToken)

        val (_, foreignCartItemToken) = brandUser.addToBrandInvoiceCart(
            cartToken = sourceCartToken,
            product = product,
            productOption = productOption,
            quantity = 2,
            customizations = listOf(itemCustomization),
            isForBrandInvoice = true,
        )

        val targetCartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = otherRetailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = Token.generate<CART>().id,
            ),
        ).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, otherRetailerUser.retailerToken, targetCartToken)

        val (_, targetCartItemToken) = brandUser.addToBrandInvoiceCart(
            cartToken = targetCartToken,
            product = product,
            productOption = productOption,
            quantity = 1,
            isForBrandInvoice = true,
        )

        assertThatThrownBy {
            createGrpcCartsServiceClient("backend")
                .UpdateBrandInvoiceOrPurchaseOrderCart()
                .executeBlocking(
                    UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                        token = targetCartToken.id,
                        items = listOf(
                            UpdateRequestCartItem(
                                token = foreignCartItemToken,
                                quantity = 5,
                                savedForLater = false,
                            ),
                        ),
                        isForBrandInvoice = true,
                    ),
                )
        }.isGrpcNotFound()

        transactor.callPrimaryReadOnly { session ->
            val targetCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, targetCartItemToken.toToken<CART_ITEM>())
            }.uniqueResult()!!
            assertThat(targetCartItem.quantity).isEqualTo(1)

            val foreignLineInTargetCart = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, foreignCartItemToken.toToken<CART_ITEM>())
            }.uniqueResult()!!
            assertThat(foreignLineInTargetCart.cartToken).isEqualTo(sourceCartToken)
        }
    }

    @Test
    fun `token-only quantity update preserves includesTester on tester lines`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val testerPrice = ProductEvent.TesterPrice(
            version = 1L,
            country = com.faire.address.Country.USA,
            countryGroup = null,
            testerPrice = moneyOf(5_00L, USD),
        )
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            testerPrices = listOf(testerPrice),
        )
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, USD),
                    retailPrice = moneyOf(20_00L, USD),
                ),
            ),
            hasTesters = true,
        )

        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = Token.generate<CART>().id,
            ),
        ).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailerUser.retailerToken, cartToken)

        val (_, cartItemToken) = brandUser.addToBrandInvoiceCart(
            cartToken = cartToken,
            product = product,
            productOption = productOption,
            quantity = 2,
            includesTester = true,
            isForBrandInvoice = true,
        )

        createGrpcCartsServiceClient("backend")
            .UpdateBrandInvoiceOrPurchaseOrderCart()
            .executeBlocking(
                UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                    token = cartToken.id,
                    items = listOf(
                        UpdateRequestCartItem(
                            token = cartItemToken,
                            quantity = 5,
                            savedForLater = false,
                        ),
                    ),
                    isForBrandInvoice = true,
                ),
            )

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, cartItemToken.toToken<CART_ITEM>())
            }.uniqueResult()!!
            assertThat(dbCartItem.quantity).isEqualTo(5)
            assertThat(dbCartItem.includesTester).isTrue()
        }
    }

    @Test
    fun `token-only update rejects requests that include customizations`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val customizationAdditionalCharges = listOf(
            ProductCustomizationAdditionalCharge(USA_GEOCONSTRAINT, moneyOf(0, USD)),
        )
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            customizations = listOf(
                ProductEvent.Customization(
                    token = customizationToken,
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 1,
                    additionalCharges = customizationAdditionalCharges,
                    active = true,
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val storedCustomizationValue = "Monogram ABC"
        val itemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.TEXT,
            value_ = storedCustomizationValue,
        )

        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = Token.generate<CART>().id,
            ),
        ).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailerUser.retailerToken, cartToken)

        val (_, cartItemToken) = brandUser.addToBrandInvoiceCart(
            cartToken = cartToken,
            product = product,
            productOption = productOption,
            quantity = 2,
            customizations = listOf(itemCustomization),
            isForBrandInvoice = true,
        )

        assertThatThrownBy {
            createGrpcCartsServiceClient("backend")
                .UpdateBrandInvoiceOrPurchaseOrderCart()
                .executeBlocking(
                    UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                        token = cartToken.id,
                        items = listOf(
                            UpdateRequestCartItem(
                                token = cartItemToken,
                                quantity = 5,
                                customizations = listOf(
                                    ItemCustomization(
                                        productCustomizationToken = customizationToken.id,
                                        type = CustomizationType.TEXT,
                                        value_ = "Ignored monogram",
                                    ),
                                ),
                                savedForLater = false,
                            ),
                        ),
                        isForBrandInvoice = true,
                    ),
                )
        }.isGrpcInvalidArgumentContaining("Token-only cart item updates cannot include customizations")

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, cartItemToken.toToken<CART_ITEM>())
            }.uniqueResult()!!
            assertThat(dbCartItem.quantity).isEqualTo(2)

            val customizations = ItemCustomizationQueries.findWiredByCartItemTokens(
                session,
                listOf(cartItemToken.toToken()),
            )
            assertThat(customizations[cartItemToken.toToken<CART_ITEM>()])
                .singleElement()
                .extracting { it.value_ }
                .isEqualTo(storedCustomizationValue)
        }
    }

    @Test
    fun `can be invoked by backend with a user session`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val cartToken = Token.generate<CART>()
        val sessionToken = "SESSION_TOKEN_${retailerUser.userToken.id}"
        sessionsClient.UpsertSession().executeBlocking(
            UpsertUserSessionDataRequest(
                data_ = listOf(
                    UserSessionData(
                        user_token = retailerUser.userToken.id,
                        session_token = sessionToken,
                        retailer_token = retailerUser.retailerToken.id,
                        roles = listOf(UserRole.RETAILER),
                    ),
                ),
            ),
        )
        val sessionCookie = cookieCodec.encode(CookieData(sessionToken))

        createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = cartToken.id,
            ),
        )
        testSetupHelper.createBrandInvoice(brand.token, retailerUser.retailerToken, cartToken)

        val response = createGrpcCartsServiceClient(
            callingServiceName = "backend",
            sessionCookie = sessionCookie,
        )
            .UpdateBrandInvoiceOrPurchaseOrderCart()
            .executeBlocking(
                UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                    token = cartToken.id,
                    items = listOf(
                        UpdateRequestCartItem(
                            productToken = product.token.id,
                            productOptionToken = productOption.token.id,
                            brandToken = brand.token.id,
                            quantity = 1,
                            savedForLater = false,
                        ),
                    ),
                    isForBrandInvoice = true,
                ),
            )

        assertThat(response.brandData).hasSize(1)
        assertThat(response.brandData.single().updatedItemTokens).hasSize(1)
    }

    private fun createGrpcCartsServiceClient(
        callingServiceName: String,
        sessionCookie: String? = null,
    ) = S2sGrpcCartsServiceClientFactory.create(
        s2sGrpcClientFactory = s2sGrpcClientFactory,
        jettyService = jettyService,
        configVars = configVars,
        callingServiceName = callingServiceName,
        sessionCookie = sessionCookie,
    )
}
