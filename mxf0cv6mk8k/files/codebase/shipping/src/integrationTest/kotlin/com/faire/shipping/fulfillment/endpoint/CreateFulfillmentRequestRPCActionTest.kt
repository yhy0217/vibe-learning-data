package com.faire.shipping.fulfillment.endpoint

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.api.isBadRequest
import com.faire.api.isConflict
import com.faire.api.isIllegalCurrencyException
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.client.fulfillment.FulfillmentOrderTags
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestTable
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.proto.CreateFulfillmentRequestRpcRequest
import com.faire.shipping.proto.FulfillmentItem
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val RECIPIENT_NAME = "Test Recipient"
private const val PREPACK_VENDOR_PRODUCT_ID = "vendor-prepack-product"
private const val PREPACK_VENDOR_INVENTORY_ID = "vendor-prepack-inventory"
private const val ORDER_AMOUNT_CENTS = 15000L

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class CreateFulfillmentRequestRPCActionTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var action: CreateFulfillmentRequestRPCAction

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var clock: TestClock

    private lateinit var fulfillmentOrderToken: Token<TokenType.FULFILLMENT_ORDER>
    private lateinit var shippingAddressToken: Token<TokenType.ADDRESS>
    private lateinit var productOptionToken1: Token<TokenType.PRODUCT_OPTION>
    private lateinit var productOptionToken2: Token<TokenType.PRODUCT_OPTION>
    private lateinit var brandOrderToken: Token<TokenType.BRAND_ORDER>

    @BeforeEach
    fun setUp() {
        fulfillmentOrderToken = Token.generate()
        shippingAddressToken = Token.generate()
        productOptionToken1 = Token.generate()
        productOptionToken2 = Token.generate()
        brandOrderToken = Token.generate()

        shippingAddressSeeder.create(token = shippingAddressToken)

        transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = Token.generate(),
                productOptionToken = productOptionToken1,
                vendorProductId = "vendor-product-1",
                vendorInventoryId = "vendor-inventory-1",
                syncedAt = clock.currentDateTime(),
            )

            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = Token.generate(),
                productOptionToken = productOptionToken2,
                vendorProductId = "vendor-product-2",
                vendorInventoryId = "vendor-inventory-2",
                syncedAt = clock.currentDateTime(),
            )
        }
    }

    @Test
    fun `successfully creates fulfillment request with valid input`() {
        val request = CreateFulfillmentRequestRpcRequest(
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            startFulfillmentAt = clock.currentTimeMillis(),
            totalOrderValue = FaireMoney(
                amountCents = 15000,
                currency = "USD",
            ),
            fulfillmentItems = listOf(
                FulfillmentItem(
                    productOptionToken = productOptionToken1.id,
                    quantity = 3,
                ),
                FulfillmentItem(
                    productOptionToken = productOptionToken2.id,
                    quantity = 5,
                ),
            ),
            shippingAddressToken = shippingAddressToken.id,
            sourceOrderReferenceId = brandOrderToken.id,
            recipientName = RECIPIENT_NAME,
            orderTags = listOf(FulfillmentOrderTags.FIRST_ORDER),
        )

        action.CreateFulfillmentRequest(request)

        transactor.callPrimaryReadOnly { session ->
            val dbFulfillmentRequest =
                session.createYawnCriteria(DbFulfillmentRequestTable) { fulfillmentRequest ->
                    addEq(fulfillmentRequest.fulfillmentOrderToken, fulfillmentOrderToken)
                }.list().single()

            assertThat(dbFulfillmentRequest.fulfillmentOrderToken).isEqualTo(fulfillmentOrderToken)
            assertThat(dbFulfillmentRequest.shippingAddressToken).isEqualTo(shippingAddressToken)
            with(dbFulfillmentRequest) {
                assertThat(token).isNotNull()
                assertThat(totalOrderValue.currency).isEqualTo(CurrencyUnit.USD.toString())
                assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
                assertThat(pushStatus).isEqualTo(PushStatus.NOT_PUSHED)
                assertThat(fulfillmentStatus).isEqualTo(FulfillmentStatus.NOT_STARTED)
                assertThat(sourceOrderReferenceId).isEqualTo(brandOrderToken.id)
                assertThat(orderTags).containsExactly(FulfillmentOrderTags.FIRST_ORDER)
            }

            val dbFulfillmentRequestItems = dbFulfillmentRequest.getFulfillmentRequestItems()
            assertThat(dbFulfillmentRequestItems).hasSize(2)
            assertThat(dbFulfillmentRequestItems.map { it.fulfillmentQuantity }).containsExactlyInAnyOrder(3, 5)
        }
    }

    @Test
    fun `rejects sourceOrderReferenceId that is a fulfillment order token`() {
        val request = CreateFulfillmentRequestRpcRequest(
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            startFulfillmentAt = clock.currentTimeMillis(),
            totalOrderValue = FaireMoney(
                amountCents = 15000,
                currency = "USD",
            ),
            fulfillmentItems = listOf(
                FulfillmentItem(
                    productOptionToken = productOptionToken1.id,
                    quantity = 3,
                ),
            ),
            shippingAddressToken = shippingAddressToken.id,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
            recipientName = RECIPIENT_NAME,
        )

        assertThatThrownBy {
            action.CreateFulfillmentRequest(request)
        }.isBadRequest("sourceOrderReferenceId must not be a fulfillment order token on the brand create path")
    }

    @Test
    fun `creates fulfillment request items with item type for tester and regular items sharing same product option`() {
        val request = CreateFulfillmentRequestRpcRequest(
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            startFulfillmentAt = clock.currentTimeMillis(),
            totalOrderValue = FaireMoney(
                amountCents = 15000,
                currency = "USD",
            ),
            fulfillmentItems = listOf(
                FulfillmentItem(
                    productOptionToken = productOptionToken1.id,
                    quantity = 6,
                    itemType = FulfillmentRequestItemType.REGULAR,
                ),
                FulfillmentItem(
                    productOptionToken = productOptionToken1.id,
                    quantity = 1,
                    itemType = FulfillmentRequestItemType.TESTER,
                ),
                FulfillmentItem(
                    productOptionToken = productOptionToken2.id,
                    quantity = 3,
                ),
            ),
            shippingAddressToken = shippingAddressToken.id,
            sourceOrderReferenceId = brandOrderToken.id,
            recipientName = RECIPIENT_NAME,
        )

        action.CreateFulfillmentRequest(request)

        transactor.callPrimaryReadOnly { session ->
            val dbFulfillmentRequest =
                session.createYawnCriteria(DbFulfillmentRequestTable) { fulfillmentRequest ->
                    addEq(fulfillmentRequest.fulfillmentOrderToken, fulfillmentOrderToken)
                }.list().single()

            val dbFulfillmentRequestItems = dbFulfillmentRequest.getFulfillmentRequestItems()

            assertThat(dbFulfillmentRequestItems).hasSize(3)

            val regularItems = dbFulfillmentRequestItems.filter { it.itemType == FulfillmentRequestItemType.REGULAR }
            assertThat(regularItems).hasSize(2)
            assertThat(regularItems.map { it.fulfillmentQuantity }).containsExactlyInAnyOrder(6, 3)

            val testerItems = dbFulfillmentRequestItems.filter { it.itemType == FulfillmentRequestItemType.TESTER }
            assertThat(testerItems.single().fulfillmentQuantity).isEqualTo(1)
        }
    }

    @Test
    fun `fails when fulfillment request already exists for order`() {
        val request = CreateFulfillmentRequestRpcRequest(
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            startFulfillmentAt = clock.currentTimeMillis(),
            totalOrderValue = FaireMoney(
                amountCents = 10000,
                currency = "USD",
            ),
            fulfillmentItems = listOf(
                FulfillmentItem(
                    productOptionToken = productOptionToken1.id,
                    quantity = 2,
                ),
            ),
            shippingAddressToken = shippingAddressToken.id,
            recipientName = RECIPIENT_NAME,
        )

        action.CreateFulfillmentRequest(request)

        assertThatThrownBy {
            action.CreateFulfillmentRequest(request)
        }.isConflict()
    }

    @Test
    fun `fails when duplicate regular items exist for the same product option`() {
        val request = CreateFulfillmentRequestRpcRequest(
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            startFulfillmentAt = clock.currentTimeMillis(),
            totalOrderValue = FaireMoney(
                amountCents = 15000,
                currency = "USD",
            ),
            fulfillmentItems = listOf(
                FulfillmentItem(
                    productOptionToken = productOptionToken1.id,
                    quantity = 6,
                    itemType = FulfillmentRequestItemType.REGULAR,
                ),
                FulfillmentItem(
                    productOptionToken = productOptionToken1.id,
                    quantity = 3,
                    itemType = FulfillmentRequestItemType.REGULAR,
                ),
            ),
            shippingAddressToken = shippingAddressToken.id,
            recipientName = RECIPIENT_NAME,
        )

        assertThatThrownBy {
            action.CreateFulfillmentRequest(request)
        }.isBadRequest("Duplicate items for same product option and item type")
    }

    @Test
    fun `rejects FULFILLMENT_REQUEST_ITEM_TYPE_UNKNOWN`() {
        val request = CreateFulfillmentRequestRpcRequest(
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            startFulfillmentAt = clock.currentTimeMillis(),
            totalOrderValue = FaireMoney(
                amountCents = 10000,
                currency = "USD",
            ),
            fulfillmentItems = listOf(
                FulfillmentItem(
                    productOptionToken = productOptionToken1.id,
                    quantity = 2,
                    itemType = FulfillmentRequestItemType.FULFILLMENT_REQUEST_ITEM_TYPE_UNKNOWN,
                ),
            ),
            shippingAddressToken = shippingAddressToken.id,
            recipientName = RECIPIENT_NAME,
        )

        assertThatThrownBy {
            action.CreateFulfillmentRequest(request)
        }.isBadRequest("FULFILLMENT_REQUEST_ITEM_TYPE_UNKNOWN is not a valid item type")
    }

    @Test
    fun `fails when product option is not mapped to vendor`() {
        val unmappedProductOption = Token.generate<TokenType.PRODUCT_OPTION>()
        val request = CreateFulfillmentRequestRpcRequest(
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            startFulfillmentAt = clock.currentTimeMillis(),
            totalOrderValue = FaireMoney(
                amountCents = 10000,
                currency = "USD",
            ),
            fulfillmentItems = listOf(
                FulfillmentItem(
                    productOptionToken = unmappedProductOption.id,
                    quantity = 2,
                ),
            ),
            shippingAddressToken = shippingAddressToken.id,
            recipientName = RECIPIENT_NAME,
        )

        assertThatThrownBy {
            action.CreateFulfillmentRequest(request)
        }.isBadRequest("Some product options are not mapped: [$unmappedProductOption]")
    }

    @Test
    fun `fails with invalid currency code`() {
        val request = CreateFulfillmentRequestRpcRequest(
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            startFulfillmentAt = clock.currentTimeMillis(),
            totalOrderValue = FaireMoney(
                amountCents = 10000,
                currency = "INVALID",
            ),
            fulfillmentItems = listOf(
                FulfillmentItem(
                    productOptionToken = productOptionToken1.id,
                    quantity = 2,
                ),
            ),
            shippingAddressToken = shippingAddressToken.id,
            recipientName = RECIPIENT_NAME,
        )

        assertThatThrownBy {
            action.CreateFulfillmentRequest(request)
        }.isIllegalCurrencyException()
    }

    @Test
    fun `fails when shipping address is missing some details even with recipientName fallback`() {
        val addressWithMissingFields = Token.generate<TokenType.ADDRESS>()

        shippingAddressSeeder.create(
            token = addressWithMissingFields,
            name = "",
            address1 = "",
            city = "San Francisco",
            state = LegacyStateOrProvince.CA,
            postalCode = "",
            country = Country.USA,
        )

        val request = CreateFulfillmentRequestRpcRequest(
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            startFulfillmentAt = clock.currentTimeMillis(),
            totalOrderValue = FaireMoney(
                amountCents = 10000,
                currency = "USD",
            ),
            fulfillmentItems = listOf(
                FulfillmentItem(
                    productOptionToken = productOptionToken1.id,
                    quantity = 2,
                ),
            ),
            shippingAddressToken = addressWithMissingFields.id,
            recipientName = RECIPIENT_NAME,
        )

        assertThatThrownBy {
            action.CreateFulfillmentRequest(request)
        }.isBadRequest("address.address1 is required")
    }

    @Test
    fun `resolves prepack items without loose option matches and mixed loose items for same option`() {
        val productToken = Token.generate<TokenType.PRODUCT>()
        val unmappedPrepackOptionToken = Token.generate<TokenType.PRODUCT_OPTION>()
        val productCollectionToken = Token.generate<TokenType.PREPACK>()
        val prepackVendorMatchToken = transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = productToken,
                productOptionToken = null,
                vendorProductId = PREPACK_VENDOR_PRODUCT_ID,
                vendorInventoryId = PREPACK_VENDOR_INVENTORY_ID,
                syncedAt = clock.currentDateTime(),
                prepackRecipe = PrepackRecipe(
                    mapOf(
                        productOptionToken1 to 2L,
                        unmappedPrepackOptionToken to 4L,
                    ),
                ),
            ).token
        }

        val request = CreateFulfillmentRequestRpcRequest(
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            startFulfillmentAt = clock.currentTimeMillis(),
            totalOrderValue = FaireMoney(
                amountCents = ORDER_AMOUNT_CENTS,
                currency = "USD",
            ),
            fulfillmentItems = listOf(
                FulfillmentItem(
                    productOptionToken = productOptionToken1.id,
                    quantity = 3,
                ),
                FulfillmentItem(
                    productOptionToken = productOptionToken1.id,
                    quantity = 4,
                    productCollectionToken = productCollectionToken.id,
                    productToken = productToken.id,
                ),
                FulfillmentItem(
                    productOptionToken = unmappedPrepackOptionToken.id,
                    quantity = 8,
                    productCollectionToken = productCollectionToken.id,
                    productToken = productToken.id,
                ),
            ),
            shippingAddressToken = shippingAddressToken.id,
            sourceOrderReferenceId = brandOrderToken.id,
            recipientName = RECIPIENT_NAME,
        )

        action.CreateFulfillmentRequest(request)

        transactor.callPrimaryReadOnly { session ->
            val dbFulfillmentRequest =
                session.createYawnCriteria(DbFulfillmentRequestTable) { fulfillmentRequest ->
                    addEq(fulfillmentRequest.fulfillmentOrderToken, fulfillmentOrderToken)
                }.list().single()

            val items = dbFulfillmentRequest.getFulfillmentRequestItems()
            assertThat(items).hasSize(2)
            val prepackItem = items.single { it.fulfillmentProductVendorMatchToken == prepackVendorMatchToken }
            assertThat(prepackItem.fulfillmentQuantity).isEqualTo(2)
            val looseItem = items.single { it.fulfillmentProductVendorMatchToken != prepackVendorMatchToken }
            assertThat(looseItem.fulfillmentQuantity).isEqualTo(3)
        }
    }
}
