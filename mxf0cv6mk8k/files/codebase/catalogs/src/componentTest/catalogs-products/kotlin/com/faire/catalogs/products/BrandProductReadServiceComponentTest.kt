package com.faire.catalogs.products

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.products.service.BrandProductReadService
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.protos.toBrandProduct
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.products.BrandProduct
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object BrandProductReadServiceComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BrandProductReadServiceComponentTest {
    @MiskTestModule
    private val module = BrandProductReadServiceComponentTestModule

    @Inject
    private lateinit var brandProductReadService: BrandProductReadService

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Inject
    private lateinit var locationAvailableFactory: DbCatalogsProductOptionLocationAvailableInventoryUnit.Factory

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        sessionDataProvider.setBrandUser(brandToken = brand.token)
    }

    @Test
    fun `getBrandProductForEditor returns TEXT customization fields`() {
        val customization = ProductCustomization(
            type = CustomizationType.TEXT,
            fieldName = "Engraving",
            retailerInputMaxChars = 50L,
            active = true,
            additionalCharges = listOf(defaultCharge()),
        )
        val product = productBuilderProvider.get()
            .addProductCustomization(customization)
            .build(brand)

        with(getBrandProductForEditor(product).customizations.single()) {
            assertThat(type).isEqualTo(CustomizationType.TEXT)
            assertThat(fieldName).isEqualTo("Engraving")
            assertThat(retailerInputMaxChars).isEqualTo(50L)
        }
    }

    @Test
    fun `getBrandProductForEditor returns LIST customization allowed values`() {
        val customization = ProductCustomization(
            type = CustomizationType.LIST,
            fieldName = "Color",
            active = true,
            additionalCharges = listOf(defaultCharge()),
            allowedValues = listOf(
                ProductCustomizationAllowedValue(value_ = "Red"),
                ProductCustomizationAllowedValue(value_ = "Blue"),
            ),
        )
        val product = productBuilderProvider.get()
            .addProductCustomization(customization)
            .build(brand)

        with(getBrandProductForEditor(product).customizations.single()) {
            assertThat(type).isEqualTo(CustomizationType.LIST)
            assertThat(fieldName).isEqualTo("Color")
            assertThat(allowedValues.map { it.value_ }).containsExactly("Red", "Blue")
        }
    }

    @Test
    fun `getBrandProductForEditor returns IMAGE customization accepted file types`() {
        val customization = ProductCustomization(
            type = CustomizationType.IMAGE,
            fieldName = "Logo",
            active = true,
            additionalCharges = listOf(defaultCharge()),
            acceptedFileTypes = listOf("png", "jpg"),
        )
        val product = productBuilderProvider.get()
            .addProductCustomization(customization)
            .build(brand)

        with(getBrandProductForEditor(product).customizations.single()) {
            assertThat(type).isEqualTo(CustomizationType.IMAGE)
            assertThat(fieldName).isEqualTo("Logo")
            assertThat(acceptedFileTypes).containsExactly("png", "jpg")
        }
    }

    @Test
    fun `getBrandProductForEditor returns the brand's inventory locations and the option's quantities at each`() {
        val product = productBuilderProvider.get().build(brand)
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val faireLocationToken = transactor.callPrimary { session ->
            val locationToken = inventoryLocationService.create(
                session = session,
                brandToken = brand.token,
                brandShippingOriginToken = Token.generate(),
                managedBy = InventoryLocationManagedBy.FAIRE,
            ).token
            locationAvailableFactory.create(
                session = session,
                brandToken = brand.token,
                productToken = product.token!!.toToken(),
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken,
                onHandUnits = InventoryQuantity.Quantity(7),
                committedUnits = InventoryQuantity.Quantity(3),
            )
            locationToken
        }

        val multiLocationInventory = actionScopedRequestInformationProvider.enteringActionScope {
            brandProductReadService.getBrandProductForEditor(
                productToken = product.token!!.toToken<PRODUCT>(),
                includeInactivePrepacks = false,
            ).multiLocationInventory
        }

        assertThat(checkNotNull(multiLocationInventory).inventoryLocations.map { it.inventoryLocationToken })
            .contains(faireLocationToken.id)
        val faireLocation = multiLocationInventory.quantitiesByLocation
            .single { it.inventoryLocationToken == faireLocationToken }
        assertThat(faireLocation.managedBy).isEqualTo(InventoryLocationManagedBy.FAIRE)
        val optionQuantities = faireLocation.quantitiesByOption.getValue(productOptionToken)
        assertThat(optionQuantities.onHand).isEqualTo(InventoryQuantity.Quantity(7))
        assertThat(optionQuantities.committed).isEqualTo(InventoryQuantity.Quantity(3))
    }

    @Test
    fun `getBrandProductForEditor skips the inventory location reads when multi-location is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false, brand.token.id)
        val product = productBuilderProvider.get().build(brand)

        val multiLocationInventory = actionScopedRequestInformationProvider.enteringActionScope {
            brandProductReadService.getBrandProductForEditor(
                productToken = product.token!!.toToken<PRODUCT>(),
                includeInactivePrepacks = false,
            ).multiLocationInventory
        }

        assertThat(multiLocationInventory).isNull()
    }

    private fun defaultCharge(): ProductCustomizationAdditionalCharge {
        return ProductCustomizationAdditionalCharge(
            geoConstraint = USA_GEOCONSTRAINT,
            additionalCharge = moneyOf(0, USD),
        )
    }

    private fun getBrandProductForEditor(product: Product): BrandProduct {
        return actionScopedRequestInformationProvider.enteringActionScope {
            brandProductReadService.getBrandProductForEditor(
                productToken = product.token!!.toToken<PRODUCT>(),
                includeInactivePrepacks = false,
            ).data.product.toBrandProduct()
        }
    }
}
