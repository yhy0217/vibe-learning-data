package com.faire.product

import com.faire.category.CategoryTestUtils
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.orders.getOrder
import com.faire.orders.listOrdersByBrandOrder
import com.faire.orders.submitOrder
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.Product.NonReturnableReason.CBD
import com.faire.proto.data.Product.NonReturnableReason.FACE_MASK
import com.faire.proto.data.Product.NonReturnableReason.HOLIDAY
import com.faire.proto.data.Product.NonReturnableReason.NOT_RETURNABLE_FOR_BRAND
import com.faire.proto.data.Product.NonReturnableReason.OVER_RETAIL_PRICE_LIMIT
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.UserRole
import com.faire.settings.ProductSetting.MAX_RETURNABLE_PRODUCT_RETAIL_PRICE
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.DbTaxonomyTypeTable
import com.faire.taxonomy.TaxonomyCoreSettings
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules", modules = [TestCoreWireCacheModule::class])
internal class BrandOrderWithProductNonReturnabilityTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var categoryTestUtils: CategoryTestUtils

    private lateinit var adminUserTester: AdminUserTester
    private lateinit var brand: Brand
    private lateinit var nonReturnablePartnerBrand: Brand
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var nonReturnableBrandUserTester: BrandUserTester
    private lateinit var retailerUserTester: RetailerUserTester

    private val holidayProduct: Product by lazy {
        productBuilderProvider.get()
            .setName("Christmas Carol")
            .setNonReturnableReason(HOLIDAY)
            .build(brand)
    }

    private val overPriceLimitProduct: Product by lazy {
        settingsMutator.writeSingleValue(MAX_RETURNABLE_PRODUCT_RETAIL_PRICE, moneyOf(100_00L, USD))
        productBuilderProvider.get()
            .addProductOptions(
                ProductOption(
                    retailPriceCents = 100_00L,
                    wholesalePriceCents = 50_00L,
                    variations = listOf(ProductVariation("letter", "A")),
                ),
                ProductOption(
                    retailPriceCents = 105_00L,
                    wholesalePriceCents = 52_50L,
                    variations = listOf(ProductVariation("letter", "B")),
                ),
            )
            .setNonReturnableReason(OVER_RETAIL_PRICE_LIMIT)
            .build(brand)
    }

    private val faceMaskProduct: Product by lazy {
        settingsMutator.writeSingleValue(
            TaxonomyCoreSettings.TAXONOMY_TYPES_TOKENS_FOR_FACE_MASKS,
            setOf(taxonomyTypeTokenByName("Coffee Beans")),
        )
        productBuilderProvider.get()
            .setTaxonomyType("Coffee Beans")
            .setName("Regular Cloth Mask")
            .setNonReturnableReason(FACE_MASK)
            .build(brand)
    }

    private val cbdProduct: Product by lazy {
        settingsMutator.writeSingleValue(
            TaxonomyCoreSettings.TAXONOMY_TYPES_TOKENS_FOR_CBD,
            setOf(taxonomyTypeTokenByName("Blanket")),
        )
        productBuilderProvider.get()
            .setTaxonomyType("Blanket")
            .setName("Green Oil")
            .setNonReturnableReason(CBD)
            .build(brand)
    }

    private val nonReturnablePartnerBrandProduct: Product by lazy {
        productBuilderProvider.get()
            .setNonReturnableReason(NOT_RETURNABLE_FOR_BRAND)
            .build(nonReturnablePartnerBrand)
    }

    @Before
    fun setUp() {
        categoryTestUtils.createCategoriesForTest()
        adminUserTester = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))
        retailerUserTester = retailerUserTesterFactory.signUp()

        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand.token!!)
        nonReturnablePartnerBrand = brandBuilderProvider.get().build()
        nonReturnableBrandUserTester = brandUserTesterFactory.signUp(nonReturnablePartnerBrand.token!!)
        settingsMutator.writeSingleValue(
            InsiderProductsSetting.NON_RETURNABLE_PARTNER_BRANDS,
            setOf(nonReturnablePartnerBrand.token!!.toToken()),
        )
    }

    @Test
    fun `non returnable products are converted into non returnable order items`() {
        val regularProduct = productBuilderProvider.get().build(brand)

        val orderItems = retailerUserTester.submitOrder(
            cases = 1,
            regularProduct,
            holidayProduct,
            faceMaskProduct,
            cbdProduct,
            overPriceLimitProduct,
        ).getBrandOrder().orderItems

        val regularOrderItem = orderItems.firstOrNull { it.productToken == regularProduct.token }!!
        assertThat(regularOrderItem.returnableUntil).isNotNull()

        for (product in listOf(holidayProduct, faceMaskProduct, cbdProduct, overPriceLimitProduct)) {
            val nonReturnableOrderItem = orderItems.firstOrNull { it.productToken == product.token }!!
            assertThat(nonReturnableOrderItem.returnableUntil).isNull()
        }

        val nonReturnableOrder = retailerUserTester.submitOrder(
            cases = 1,
            nonReturnablePartnerBrandProduct,
        )
        assertThat(nonReturnableOrder.getBrandOrder().orderItems.first().returnableUntil).isNull()
        val brandOrderData = retailerUserTester.listOrdersByBrandOrder().orders.single {
            it.token == nonReturnableOrder.getBrandOrderToken()
        }
        assertThat(brandOrderData.returnEligible).isFalse()
    }

    @Test
    fun `non-returnable product because non-returnable-partner-brand`() {
        val product1 = productBuilderProvider.get().build(brand)

        val product2 = nonReturnablePartnerBrandProduct

        // Check brand order has hasNonReturnablePartnerBrand set
        val orderTester = retailerUserTester.submitOrder(product1, product2)
        val orderResponse = retailerUserTester.getOrder(orderTester.getOrderToken()).ordersResponse
        with(orderResponse.orders.single().brandOrders) {
            assertThat(first().hasNonReturnablePartnerBrand).isFalse()
            assertThat(last().hasNonReturnablePartnerBrand).isTrue()
        }
    }

    private fun taxonomyTypeTokenByName(taxonomyTypeName: String): Token<TAXONOMY_TYPE> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbTaxonomyTypeTable) { taxonomyTypes ->
                addEq(taxonomyTypes.name, taxonomyTypeName)
                project(taxonomyTypes.token)
            }.uniqueResult()!!
        }
    }
}
