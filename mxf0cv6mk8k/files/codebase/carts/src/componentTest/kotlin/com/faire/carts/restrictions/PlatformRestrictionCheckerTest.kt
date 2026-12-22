package com.faire.carts.restrictions

import com.faire.api.isBadRequest
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsBrand
import com.faire.carts.CartRetailerFixture
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.localization.StringTranslator
import com.faire.proto.data.BrandRestrictionReason
import com.faire.settings.DefaultSettingsModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class PlatformRestrictionCheckerTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            install(NoopStringTranslatorModule)
            bind<PlatformRestrictionChecker.DataLoader>().to<FakePlatformRestrictionCheckerDataLoader>()
        }
    }

    @Inject
    private lateinit var checker: PlatformRestrictionChecker

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var platformRestrictionCheckerDataLoader: FakePlatformRestrictionCheckerDataLoader

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `null retailer does not throw`() {
        platformRestrictionCheckerDataLoader.brands = listOf()
        assertThatCode {
            checker.verifyRestrictions(null, listOf(createCartItem()), createProductOptionMap())
        }.doesNotThrowAnyException()
    }

    @Test
    fun `no restrictions active does not throw`() {
        platformRestrictionCheckerDataLoader.brands = listOf(createBrand(forbidsOnlineOnly = true))
        assertThatCode {
            checker.verifyRestrictions(createRetailer(), listOf(createCartItem()), createProductOptionMap())
        }.doesNotThrowAnyException()
    }

    @Test
    fun `empty brand list does not throw`() {
        assertThatCode {
            checker.verifyRestrictions(createRetailer(onlineOnly = true), listOf(createCartItem()), createProductOptionMap())
        }.doesNotThrowAnyException()
    }

    @Test
    fun `online only retailer blocked by restricting brand`() {
        platformRestrictionCheckerDataLoader.brands = listOf(createBrand(forbidsOnlineOnly = true))
        assertThatThrownBy {
            checker.verifyRestrictions(createRetailer(onlineOnly = true), listOf(createCartItem()), createProductOptionMap())
        }.isBadRequest(
            stringTranslator.get("cart.errors.online_only_retailer", "Test Brand", "Test Retailer"),
        )
    }

    @Test
    fun `online only retailer not blocked when brand allows`() {
        platformRestrictionCheckerDataLoader.brands = listOf(createBrand(forbidsOnlineOnly = false))
        assertThatCode {
            checker.verifyRestrictions(createRetailer(onlineOnly = true), listOf(createCartItem()), createProductOptionMap())
        }.doesNotThrowAnyException()
    }

    @Test
    fun `social seller retailer blocked by restricting brand`() {
        platformRestrictionCheckerDataLoader.brands = listOf(createBrand(forbidsSocialMedia = true))
        assertThatThrownBy {
            checker.verifyRestrictions(createRetailer(socialSeller = true), listOf(createCartItem()), createProductOptionMap())
        }.isBadRequest(
            stringTranslator.get("cart.errors.social_seller_retailer", "Test Brand", "Test Retailer"),
        )
    }

    @Test
    fun `social seller retailer not blocked when brand allows`() {
        platformRestrictionCheckerDataLoader.brands = listOf(createBrand(forbidsSocialMedia = false))
        assertThatCode {
            checker.verifyRestrictions(createRetailer(socialSeller = true), listOf(createCartItem()), createProductOptionMap())
        }.doesNotThrowAnyException()
    }

    @Test
    fun `business use buyer blocked by restricting brand`() {
        platformRestrictionCheckerDataLoader.brands = listOf(createBrand(forbidsBusinessUse = true))
        assertThatThrownBy {
            checker.verifyRestrictions(createRetailer(isReseller = false), listOf(createCartItem()), createProductOptionMap())
        }.isBadRequest(
            stringTranslator.get("cart.errors.business_use_buyer_retailer", "Test Brand", "Test Retailer"),
        )
    }

    @Test
    fun `business use buyer not blocked when brand allows`() {
        platformRestrictionCheckerDataLoader.brands = listOf(createBrand(forbidsBusinessUse = false))
        assertThatCode {
            checker.verifyRestrictions(createRetailer(isReseller = false), listOf(createCartItem()), createProductOptionMap())
        }.doesNotThrowAnyException()
    }

    @Test
    fun `business use buyer not blocked when isReseller is null (fail-open)`() {
        platformRestrictionCheckerDataLoader.brands = listOf(createBrand(forbidsBusinessUse = true))
        assertThatCode {
            checker.verifyRestrictions(createRetailer(isReseller = null), listOf(createCartItem()), createProductOptionMap())
        }.doesNotThrowAnyException()
    }

    @Test
    fun `online restriction takes priority over social seller`() {
        platformRestrictionCheckerDataLoader.brands = listOf(createBrand(forbidsOnlineOnly = true, forbidsSocialMedia = true))
        assertThatThrownBy {
            checker.verifyRestrictions(
                createRetailer(onlineOnly = true, socialSeller = true),
                listOf(createCartItem()),
                createProductOptionMap(),
            )
        }.isBadRequest(
            stringTranslator.get("cart.errors.online_only_retailer", "Test Brand", "Test Retailer"),
        )
    }

    @Test
    fun `social seller restriction takes priority over business use buyer`() {
        platformRestrictionCheckerDataLoader.brands = listOf(createBrand(forbidsSocialMedia = true, forbidsBusinessUse = true))
        assertThatThrownBy {
            checker.verifyRestrictions(
                createRetailer(socialSeller = true, isReseller = false),
                listOf(createCartItem()),
                createProductOptionMap(),
            )
        }.isBadRequest(
            stringTranslator.get("cart.errors.social_seller_retailer", "Test Brand", "Test Retailer"),
        )
    }

    @Test
    fun `zero quantity items are not checked`() {
        platformRestrictionCheckerDataLoader.brands = listOf(createBrand(forbidsOnlineOnly = true))
        assertThatCode {
            checker.verifyRestrictions(createRetailer(onlineOnly = true), listOf(createCartItem(quantity = 0)), createProductOptionMap())
        }.doesNotThrowAnyException()
    }

    @ParameterizedTest
    @EnumSource(
        value = BrandRestrictionReason::class,
        names = ["ONLINE_ONLY", "SOCIAL_SELLER", "BUSINESS_USE_BUYER"],
    )
    fun `all platform restriction types throw when active`(reason: BrandRestrictionReason) {
        platformRestrictionCheckerDataLoader.brands = listOf(
            createBrand(forbidsOnlineOnly = true, forbidsSocialMedia = true, forbidsBusinessUse = true),
        )
        val retailer = when (reason) {
            BrandRestrictionReason.ONLINE_ONLY -> createRetailer(onlineOnly = true)
            BrandRestrictionReason.SOCIAL_SELLER -> createRetailer(socialSeller = true)
            BrandRestrictionReason.BUSINESS_USE_BUYER -> createRetailer(isReseller = false)
            else -> error("Unexpected reason: $reason")
        }
        assertThatThrownBy {
            checker.verifyRestrictions(retailer, listOf(createCartItem()), createProductOptionMap())
        }.isBadRequest()
    }

    @Test
    fun `error message is localized through string translator`() {
        platformRestrictionCheckerDataLoader.brands = listOf(createBrand(forbidsOnlineOnly = true))
        assertThatThrownBy {
            checker.verifyRestrictions(createRetailer(onlineOnly = true), listOf(createCartItem()), createProductOptionMap())
        }.isBadRequest(
            stringTranslator.get("cart.errors.online_only_retailer", "Test Brand", "Test Retailer"),
        )
    }

    private fun createRetailer(
        onlineOnly: Boolean = false,
        socialSeller: Boolean = false,
        isReseller: Boolean? = null,
    ): CartRetailer {
        return CartRetailerFixture.create(
            token = retailerToken,
            name = "Test Retailer",
            onlineOnly = onlineOnly,
            socialSeller = socialSeller,
            isReseller = isReseller,
        )
    }

    private fun createBrand(
        forbidsOnlineOnly: Boolean = false,
        forbidsSocialMedia: Boolean = false,
        forbidsBusinessUse: Boolean = false,
    ): BrandRestrictionsBrand {
        return BrandRestrictionsBrand(
            token = brandToken,
            forbidsOnlineOnlyRetailers = forbidsOnlineOnly,
            forbidsSocialMediaOnlyRetailers = forbidsSocialMedia,
            forbidsBusinessUseBuyers = forbidsBusinessUse,
            restrictedGeoConstraints = listOf(),
            forbiddenStates = listOf(),
            nonLocalizedName = "Test Brand",
        )
    }

    private fun createCartItem(quantity: Long = 1): UpdateRequestCartItem {
        return UpdateRequestCartItem(
            productOptionToken = productOptionToken,
            quantity = quantity,
        )
    }

    private fun createProductOptionMap(): Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate> {
        return mapOf(
            productOptionToken to CartProductOptionForCartUpdate(
                token = productOptionToken,
                name = "Test Option",
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                styleName = null,
                englishStyleName = null,
                orderabilityType = null,
                isPreorder = false,
                expectedShipWindow = null,
                isDeleted = false,
                lifecycleState = null,
                hasTesters = false,
                isForSale = true,
                tariffCode = null,
                predictedTariffCode = null,
                prices = listOf(),
            ),
        )
    }
}
