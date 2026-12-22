package com.faire.catalogs.products.fulfillment

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.InventoryQuantitiesByLocationReader
import com.faire.catalogs.inventory.api.LocationInventoryQuantities
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.fulfillment.service.FulfilledByFaireProductOptionDeletionValidator
import com.faire.catalogs.products.service.ProductDeletionException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.products.inventory.InventoryQuantity
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfilledByFaireProductOptionDeletionValidatorTest {
    private val session: ReadSession = mockk()
    private val inventoryQuantitiesByLocationReader: InventoryQuantitiesByLocationReader = mockk()
    private val validator = FulfilledByFaireProductOptionDeletionValidator(
        inventoryQuantitiesByLocationReader = inventoryQuantitiesByLocationReader,
    )

    private val brandToken = Token.generate<BRAND>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val otherOptionToken = Token.generate<PRODUCT_OPTION>()
    private val dbOption = mockk<DbCatalogProductOption> {
        every { token } returns optionToken
        every { brandToken } returns this@FulfilledByFaireProductOptionDeletionValidatorTest.brandToken
    }

    @BeforeEach
    fun setUp() {
        mockkObject(InventoryLocationQueries)
        givenBrandHasFaireLocation(true)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(InventoryLocationQueries)
    }

    @Test
    fun `blocks deleting an option with on-hand at the Faire location`() {
        givenLocations(
            location(InventoryLocationManagedBy.BRAND, optionToken to 0L),
            location(InventoryLocationManagedBy.FAIRE, optionToken to 3L),
        )

        assertThatThrownBy { validator.checkProductOptionHasNoFaireInventory(session, dbOption) }
            .isInstanceOfSatisfying(ProductDeletionException::class.java) { exception ->
                assertThat(exception.type)
                    .isEqualTo(ProductDeletionException.Type.CANNOT_DELETE_FULFILLED_BY_FAIRE_OPTION_WITH_INVENTORY)
            }
    }

    @Test
    fun `allows deleting an option whose on-hand is only at the brand location`() {
        givenLocations(
            location(InventoryLocationManagedBy.BRAND, optionToken to 7L),
            location(InventoryLocationManagedBy.FAIRE, optionToken to 0L),
        )

        assertThatCode { validator.checkProductOptionHasNoFaireInventory(session, dbOption) }
            .doesNotThrowAnyException()
    }

    @Test
    fun `blocks deleting a product when any option has on-hand at the Faire location`() {
        givenLocations(
            location(InventoryLocationManagedBy.FAIRE, optionToken to 0L, otherOptionToken to 1L),
        )
        val dbProduct = mockk<DbCatalogProduct> {
            every { brandToken } returns this@FulfilledByFaireProductOptionDeletionValidatorTest.brandToken
            every { getNonDeletedOptions() } returns listOf(
                dbOption,
                mockk { every { token } returns otherOptionToken },
            )
        }

        assertThatThrownBy { validator.checkProductHasNoOptionsWithFaireInventory(session, dbProduct) }
            .isInstanceOf(ProductDeletionException::class.java)
    }

    @Test
    fun `skips the location read when the brand has no Faire location`() {
        givenBrandHasFaireLocation(false)

        assertThatCode { validator.checkProductOptionHasNoFaireInventory(session, dbOption) }
            .doesNotThrowAnyException()
    }

    private fun quantities(onHand: Long): OptionInventoryQuantities = OptionInventoryQuantities(
        onHand = InventoryQuantity.Quantity.get(onHand),
        committed = InventoryQuantity.Quantity.Zero,
    )

    private fun givenBrandHasFaireLocation(hasFaireLocation: Boolean) {
        every {
            InventoryLocationQueries.findByBrandTokenAndManagedBy(session, brandToken, InventoryLocationManagedBy.FAIRE)
        } returns if (hasFaireLocation) listOf(mockk<DbInventoryLocation>()) else listOf()
    }

    private fun givenLocations(vararg locations: LocationInventoryQuantities) {
        every {
            inventoryQuantitiesByLocationReader.getQuantitiesByLocationInSession(session, brandToken, any())
        } returns locations.toList()
    }

    private fun location(
        managedBy: InventoryLocationManagedBy,
        vararg onHandByOption: Pair<Token<PRODUCT_OPTION>, Long>,
    ): LocationInventoryQuantities = LocationInventoryQuantities(
        inventoryLocationToken = Token.generate<INVENTORY_LOCATION>(),
        managedBy = managedBy,
        quantitiesByOption = onHandByOption.associate { (optionToken, onHand) -> optionToken to quantities(onHand) },
    )
}
