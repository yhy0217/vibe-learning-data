package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.address.GeoConstraints
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.queries.ProductCustomizationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.geo.GeoConstraint
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private val ZERO_USD = FaireMoney(amountCents = 0, currency = "USD")

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class RepairMissingCustomizationFeesBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject private lateinit var backfila: Backfila
    @Inject private lateinit var brandBuilderProvider: Provider<BrandBuilder>
    @Inject private lateinit var brandUserTesterFactory: BrandUserTester.Factory
    @Inject private lateinit var productBuilderProvider: Provider<ProductBuilder>
    @Inject private lateinit var transactor: Transactor
    @Inject private lateinit var customizationFactory: DbCatalogProductCustomization.Factory
    @Inject private lateinit var eventBus: TestEventBus
    @Inject private lateinit var clock: TestClock

    @Test
    fun `restores canonical zero in place and leaves other history deleted`() {
        val product = createProduct()
        val field = createCustomization(
            product,
            charges = listOf(usaCharge(), canadaCharge()),
            deleteCharges = true,
        )
        val before = fees(field)
        assertThat(before).hasSize(2).allSatisfy { assertThat(it.deleted).isTrue() }
        eventBus.clearEvents<ProductCustomizationEvent>()
        eventBus.clearEvents<ProductEvent>()
        clock.advance(1, TimeUnit.SECONDS)

        runBackfill()

        val expected = before.map { row ->
            if (row.geo == GeoConstraints.USA_GEOCONSTRAINT) row.copy(deleted = false) else row
        }
        assertThat(fees(field)).containsExactlyInAnyOrderElementsOf(expected)
        assertThat(eventBus.takeEvents<ProductCustomizationEvent>().filter { it.token == field }).singleElement()
            .satisfies({ event ->
                assertThat(event.additionalChargeAmount.map { it.chargeAmount }).containsExactly(ZERO_USD)
            })
        assertThat(eventBus.takeEvents<ProductEvent>().filter { it.token == product }).singleElement()
            .satisfies({ event ->
                assertThat(event.customizations.single().additionalCharges).containsExactly(usaCharge())
            })

        runBackfill()

        assertThat(fees(field)).containsExactlyInAnyOrderElementsOf(expected)
        assertThat(eventBus.takeEvents<ProductCustomizationEvent>()).isEmpty()
        assertThat(eventBus.takeEvents<ProductEvent>()).isEmpty()
    }

    @Test
    fun `inserts a shop currency zero for an inactive field with no history without changing a live fee`() {
        val brand = brandBuilderProvider.get().setShopCurrency(CurrencyUnit.CAD).build()
        val product = createProduct(brand)
        val missing = createCustomization(product, active = false)
        val valid = createCustomization(product, charges = listOf(canadaCharge(cents = 250)))
        val before = fees(valid)
        eventBus.clearEvents<ProductCustomizationEvent>()

        runBackfill()

        val inserted = fees(missing).single()
        with(inserted) {
            assertThat(geo).isEqualTo(GeoConstraints.CAN_GEOCONSTRAINT)
            assertThat(amount).isEqualTo(FaireMoney(amountCents = 0, currency = "CAD"))
            assertThat(deleted).isFalse()
        }
        assertThat(fees(valid)).containsExactlyElementsOf(before)
        val event = eventBus.takeEvents<ProductCustomizationEvent>().single()
        with(event) {
            assertThat(token).isEqualTo(missing)
            assertThat(active).isFalse()
            assertThat(additionalChargeAmount.map { it.chargeAmount }).containsExactly(inserted.amount)
        }

        runBackfill()

        assertThat(fees(missing)).containsExactly(inserted)
        assertThat(eventBus.takeEvents<ProductCustomizationEvent>()).isEmpty()
    }

    @Test
    fun `dry run leaves both restorable history and never priced fields unchanged without publishing events`() {
        val product = createProduct()
        val historical = createCustomization(product, charges = listOf(usaCharge()), deleteCharges = true)
        val neverPriced = createCustomization(product, active = false)
        val before = fees(historical)
        eventBus.clearEvents<ProductCustomizationEvent>()

        runBackfill(dryRun = true)

        assertThat(fees(historical)).containsExactlyElementsOf(before)
        assertThat(fees(neverPriced)).isEmpty()
        assertThat(eventBus.takeEvents<ProductCustomizationEvent>()).isEmpty()
    }

    @Test
    fun `leaves mixed paid history and zero history without a canonical row untouched`() {
        val product = createProduct()
        val paid = createCustomization(
            product,
            charges = listOf(usaCharge(), canadaCharge(cents = 799)),
            deleteCharges = true,
        )
        val nonCanonical = createCustomization(product, charges = listOf(canadaCharge()), deleteCharges = true)
        val paidBefore = fees(paid)
        val nonCanonicalBefore = fees(nonCanonical)
        eventBus.clearEvents<ProductCustomizationEvent>()

        runBackfill()

        assertThat(fees(paid)).containsExactlyInAnyOrderElementsOf(paidBefore)
        assertThat(fees(nonCanonical)).containsExactlyElementsOf(nonCanonicalBefore)
        assertThat(eventBus.takeEvents<ProductCustomizationEvent>()).isEmpty()
    }

    @Test
    fun `honors a product token pilot and excludes deleted products from the full scan`() {
        val brand = brandBuilderProvider.get().build()
        val included = createProduct(brand)
        val omitted = createProduct(brand)
        val deleted = createProduct(brand)
        val includedField = createCustomization(included)
        val omittedField = createCustomization(omitted)
        val deletedField = createCustomization(deleted)
        brandUserTesterFactory.signUp(brand).deleteProduct(deleted.id)

        runBackfill(product = included)

        assertThat(fees(includedField)).hasSize(1)
        assertThat(fees(omittedField)).isEmpty()
        assertThat(fees(deletedField)).isEmpty()

        runBackfill()

        assertThat(fees(omittedField)).hasSize(1)
        assertThat(fees(deletedField)).isEmpty()
    }

    private fun createProduct(brand: BrandEvent = brandBuilderProvider.get().build()): Token<PRODUCT> =
        productBuilderProvider.get().build(brand).token!!.toToken()

    private fun createCustomization(
        product: Token<PRODUCT>,
        active: Boolean = true,
        charges: List<ProductCustomizationAdditionalCharge> = listOf(),
        deleteCharges: Boolean = false,
    ): Token<PRODUCT_CUSTOMIZATION> {
        return transactor.callPrimary { session ->
            val customization = customizationFactory.create(
                session = session,
                dbProduct = ProductQueries.findByToken(session, product),
                productCustomization = ProductCustomization(
                    type = CustomizationType.TEXT,
                    instructions = "Enter your personalization",
                    active = active,
                    additionalCharges = charges,
                ),
                localeKey = LocaleKey.ENGLISH,
            )
            if (deleteCharges) {
                for (charge in customization.allAdditionalChargeAmounts) {
                    charge.deleted = true
                    session.update(charge)
                }
            }
            customization.token
        }
    }

    private fun runBackfill(dryRun: Boolean = false, product: Token<PRODUCT>? = null) {
        backfila.runBackfill<RepairMissingCustomizationFeesBackfill, _>(
            dryRun = dryRun,
            params = RepairMissingCustomizationFeesBackfill.Parameters(productTokens = product?.id.orEmpty()),
        )
    }

    private fun fees(field: Token<PRODUCT_CUSTOMIZATION>): List<FeeRow> =
        transactor.callPrimaryReadOnly { session ->
            ProductCustomizationQueries.findByToken(session, field).allAdditionalChargeAmounts.map {
                FeeRow(it.id.longValue(), it.geoConstraint, it.chargeAmount, it.deleted)
            }
        }

    private fun usaCharge(): ProductCustomizationAdditionalCharge = ProductCustomizationAdditionalCharge(
        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
        additionalCharge = ZERO_USD,
    )

    private fun canadaCharge(cents: Long = 0): ProductCustomizationAdditionalCharge = ProductCustomizationAdditionalCharge(
        geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
        additionalCharge = FaireMoney(amountCents = cents, currency = "CAD"),
    )

    private data class FeeRow(val id: Long, val geo: GeoConstraint, val amount: FaireMoney, val deleted: Boolean)
}
