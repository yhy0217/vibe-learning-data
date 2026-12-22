package com.faire.product

import com.faire.catalogs.products.updateProduct
import com.faire.category.CategoryTestUtils
import com.faire.common.toToken
import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.pdp.BackendProductPageModule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.Product.NonReturnableReason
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
@ShareInjectorByModule(
    moduleName = "ProductIntegrationTestModules",
    modules = [
        TestCoreWireCacheModule::class,
        BackendExclusivityAgreementModule::class,
        BackendProductPageModule::class,
    ],
)
internal class ProductNonReturnabilityTest {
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

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var adminUserTester: AdminUserTester
    private lateinit var brand: Brand
    private lateinit var nonReturnablePartnerBrand: Brand
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var nonReturnableBrandUserTester: BrandUserTester
    private lateinit var retailerUserTester: RetailerUserTester

    private val holidayProduct: Product by lazy {
        productBuilderProvider.get()
            .setName("Christmas Carol")
            .setNonReturnableReason(NonReturnableReason.HOLIDAY)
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
            .setNonReturnableReason(NonReturnableReason.OVER_RETAIL_PRICE_LIMIT)
            .build(brand)
    }

    private val faceMaskProduct: Product by lazy {
        addTaxonomyTypeNameToFaceMaskSetting("Coffee Beans")
        productBuilderProvider.get()
            .setTaxonomyType("Coffee Beans")
            .setName("Regular Cloth Mask")
            .setNonReturnableReason(NonReturnableReason.FACE_MASK)
            .build(brand)
    }

    private val cbdProduct: Product by lazy {
        addTaxonomyTypeNameToCBDSetting("Blanket")
        productBuilderProvider.get()
            .setTaxonomyType("Blanket")
            .setName("Green Oil")
            .setNonReturnableReason(NonReturnableReason.CBD)
            .build(brand)
    }

    private val nonReturnablePartnerBrandProduct: Product by lazy {
        productBuilderProvider.get()
            .setNonReturnableReason(NonReturnableReason.NOT_RETURNABLE_FOR_BRAND)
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

    private fun addTaxonomyTypeNameToFaceMaskSetting(taxonomyTypeName: String) {
        val maskProductTaxonomyTypeToken = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbTaxonomyTypeTable) { taxonomyTypes ->
                addEq(taxonomyTypes.name, taxonomyTypeName)
            }.uniqueResult()!!.token
        }

        settingsMutator.writeSingleValue(
            TaxonomyCoreSettings.TAXONOMY_TYPES_TOKENS_FOR_FACE_MASKS,
            setOf(maskProductTaxonomyTypeToken),
        )
    }

    private fun addTaxonomyTypeNameToCBDSetting(taxonomyTypeName: String) {
        val cbdProductTaxonomyTypeToken = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbTaxonomyTypeTable) { taxonomyTypes ->
                addEq(taxonomyTypes.name, taxonomyTypeName)
            }.uniqueResult()!!.token
        }

        settingsMutator.writeSingleValue(
            TaxonomyCoreSettings.TAXONOMY_TYPES_TOKENS_FOR_CBD,
            setOf(cbdProductTaxonomyTypeToken),
        )
    }

    @Test
    fun `not returnable product copies are replaced by final sale copies in PDP if touchpoints improvement setting is on`() {
        retailerUserTester.assertProductNonReturnableReason(
            holidayProduct.token!!,
            NonReturnableReason.HOLIDAY,
            "Seasonal items are final sale.",
            true,
        )
        retailerUserTester.assertProductNonReturnableReason(
            overPriceLimitProduct.token!!,
            NonReturnableReason.OVER_RETAIL_PRICE_LIMIT,
            "This product is final sale.",
            true,
        )
        retailerUserTester.assertProductNonReturnableReason(
            faceMaskProduct.token!!,
            NonReturnableReason.FACE_MASK,
            "Face masks are final sale.",
            true,
        )
        retailerUserTester.assertProductNonReturnableReason(
            cbdProduct.token!!,
            NonReturnableReason.CBD,
            "CBD products are final sale.",
            true,
        )
        retailerUserTester.assertProductNonReturnableReason(
            nonReturnablePartnerBrandProduct.token!!,
            NonReturnableReason.NOT_RETURNABLE_FOR_BRAND,
            "This product is final sale.",
            true,
        )

        updateAndAssertProductNonReturnableReason(NonReturnableReason.DISPLAY_PRODUCT, "Displays can’t be returned.", true)
        updateAndAssertProductNonReturnableReason(NonReturnableReason.UNKNOWN, "This product is final sale.", true)
        updateAndAssertProductNonReturnableReason(NonReturnableReason.FOOD, "Food items are final sale.", true)
        updateAndAssertProductNonReturnableReason(NonReturnableReason.IS_SAMPLE, "Food samples can’t be returned.", true)
        updateAndAssertProductNonReturnableReason(NonReturnableReason.MIX_AND_MATCH, "This product is final sale.", true)
    }

    private fun updateAndAssertProductNonReturnableReason(
        nonReturnableReason: NonReturnableReason,
        reasonCopy: String,
        updatedTouchpoints: Boolean = false,
    ) {
        val product = productBuilderProvider.get().build(brand)
        serviceEventFixture.updateProduct(product.token!!.toToken()) {
            it.copy(nonReturnableReason = nonReturnableReason)
        }
        retailerUserTester.assertProductNonReturnableReason(
            product.token!!,
            nonReturnableReason,
            reasonCopy,
            updatedTouchpoints,
        )
    }
}

private fun RetailerUserTester.assertProductNonReturnableReason(
    productToken: String,
    reason: NonReturnableReason,
    expectedCopy: String,
    updatedTouchpoints: Boolean = false,
) {
    with(getRetailerPdpResponseByToken(productToken).product!!.purchaseInformation!!.nonReturnableReasonData!!) {
        assertThat(nonReturnableReason).isEqualTo(reason)
        assertThat(defaultMessage).isEqualTo(expectedCopy)
        if (updatedTouchpoints) {
            assertThat(shortMessage).isEqualTo("Final sale.")
        } else {
            assertThat(shortMessage).isEqualTo("Not returnable")
        }
    }
}
