package com.faire.shipping.fulfillment.service

import com.faire.api.isIllegalStateException
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.fulfillment.client.FakeBackendShipmentFulfillmentClient
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentState
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentProductVendorMatchDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentProductIdentifier
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentShipment
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.entry
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class RealFulfillmentShipmentEventsServiceTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var fulfillmentShipmentEventsService: RealFulfillmentShipmentEventsService

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var backendShipmentFulfillmentClient: FakeBackendShipmentFulfillmentClient

    @Inject
    private lateinit var fulfillmentRequestService: FulfillmentRequestService

    @Inject
    private lateinit var fulfillmentShipmentDbSeeder: FulfillmentShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentProductVendorMatchDbSeeder: FulfillmentProductVendorMatchDbSeeder

    private lateinit var productOptionToken1: Token<PRODUCT_OPTION>
    private lateinit var productOptionToken2: Token<PRODUCT_OPTION>
    private lateinit var vendorMatchToken1: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>
    private lateinit var vendorMatchToken2: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>
    private lateinit var shippingAddressToken: Token<ADDRESS>

    @BeforeEach
    fun setUp() {
        productOptionToken1 = Token.generate()
        productOptionToken2 = Token.generate()

        shippingAddressToken = shippingAddressSeeder.create()

        transactor.callPrimary { session ->
            val vendorMatch1 = dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = Token.generate<PRODUCT>(),
                productOptionToken = productOptionToken1,
                vendorProductId = "vendor-product-1",
                vendorInventoryId = "vendor-inventory-1",
                syncedAt = clock.currentDateTime(),
            )
            vendorMatchToken1 = vendorMatch1.token

            val vendorMatch2 = dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = Token.generate<PRODUCT>(),
                productOptionToken = productOptionToken2,
                vendorProductId = "vendor-product-2",
                vendorInventoryId = "vendor-inventory-2",
                syncedAt = clock.currentDateTime(),
            )
            vendorMatchToken2 = vendorMatch2.token
        }
    }

    @Test
    fun `creates fulfillment shipment and links request items`() {
        val originalFulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = Token.generate(),
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime(),
            totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken1, quantity = 3),
                ParsedFulfillmentItem(productOptionToken = productOptionToken2, quantity = 5),
            ),
            sourceOrderReferenceId = null,
            recipientName = "Test Recipient",
        )

        val fulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = originalFulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-123",
            trackingNumber = "1Z999AA10123456784",
            carrier = "UPS",
            fulfillmentPrice = moneyOf(1500, CurrencyUnit.USD.toString()),
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 1),
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken2, quantity = 5),
            ),
        )
        val fulfillmentShipmentToken2 = createFulfillmentShipment(
            fulfillmentRequestToken = originalFulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-1234",
            trackingNumber = "1Z999AA10123456785",
            carrier = "USPS",
            fulfillmentPrice = moneyOf(1400, CurrencyUnit.USD.toString()),
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 2),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val fulfillmentRequestItemByVendorMatch = FulfillmentRequestQueries
                .findByToken(session, originalFulfillmentRequestToken)
                .getFulfillmentRequestItems()
                .associateBy { it.fulfillmentProductVendorMatchToken }
            val fulfillmentRequestItemToken1 = fulfillmentRequestItemByVendorMatch.getValue(vendorMatchToken1).token
            val fulfillmentRequestItemToken2 = fulfillmentRequestItemByVendorMatch.getValue(vendorMatchToken2).token

            val dbFulfillmentShipments = FulfillmentShipmentQueries.findByFulfillmentRequestToken(
                session,
                originalFulfillmentRequestToken,
            )

            with(dbFulfillmentShipments.single { it.token == fulfillmentShipmentToken }) {
                assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
                assertThat(externalShipmentId).isEqualTo("shipbob-shipment-123")
                assertThat(trackingCode).isEqualTo("1Z999AA10123456784")
                assertThat(carrier).isEqualTo("UPS")
                assertThat(fulfillmentShipmentStatus).isEqualTo(FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP)
                assertThat(fulfillmentCost).isEqualToUSD(15_00L)

                val fulfillmentShipmentItems = getFulfillmentShipmentItems()
                assertThat(fulfillmentShipmentItems).hasSize(2)
                val fulfillmentShipmentItem1 = fulfillmentShipmentItems
                    .single { it.fulfillmentRequestItemToken == fulfillmentRequestItemToken1 }
                assertThat(fulfillmentShipmentItem1.quantity).isEqualTo(1L)
                val fulfillmentShipmentItem2 = fulfillmentShipmentItems
                    .single { it.fulfillmentRequestItemToken == fulfillmentRequestItemToken2 }
                assertThat(fulfillmentShipmentItem2.quantity).isEqualTo(5L)
            }
            with(dbFulfillmentShipments.single { it.token == fulfillmentShipmentToken2 }) {
                assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
                assertThat(externalShipmentId).isEqualTo("shipbob-shipment-1234")
                assertThat(trackingCode).isEqualTo("1Z999AA10123456785")
                assertThat(carrier).isEqualTo("USPS")
                assertThat(fulfillmentShipmentStatus).isEqualTo(FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP)
                assertThat(fulfillmentCost).isEqualToUSD(14_00L)
                val fulfillmentShipmentItems = getFulfillmentShipmentItems()
                assertThat(fulfillmentShipmentItems.single().quantity).isEqualTo(2L)
                assertThat(fulfillmentShipmentItems.single().fulfillmentRequestItemToken)
                    .isEqualTo(fulfillmentRequestItemToken1)
            }
        }
    }

    @Test
    fun `returns existing shipment token when duplicate externalShipmentId`() {
        val fulfillmentRequestToken = createFulfillmentRequestWithItem()

        val externalShipmentId = "shipbob-shipment-duplicate"

        val firstFulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = externalShipmentId,
        )

        val secondFulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = externalShipmentId,
            trackingNumber = "TRACK456",
            carrier = "UPS",
            fulfillmentPrice = moneyOf(2000, CurrencyUnit.USD.toString()),
        )

        assertThat(secondFulfillmentShipmentToken).isEqualTo(firstFulfillmentShipmentToken)

        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentShipments = FulfillmentShipmentQueries.findByFulfillmentRequestToken(
                session = session,
                fulfillmentRequestToken = fulfillmentRequestToken,
            )
            val fulfillmentShipmentItems = dbFulfillmentShipments.single().getFulfillmentShipmentItems()
            assertThat(fulfillmentShipmentItems.single().quantity).isEqualTo(3L)
        }
    }

    @Test
    fun `links a saved box instead of adding a row`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequestWithItem(fulfillmentOrderToken = fulfillmentOrderToken)
        val savedBoxToken = fulfillmentShipmentDbSeeder.seedUnlinked(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-saved",
            trackingCode = "TRACK-SAVED",
            carrier = "USPS",
        )

        val fulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-saved",
            trackingNumber = "TRACK123",
            carrier = "UPS",
            fulfillmentPrice = moneyOf(1500, CurrencyUnit.USD.toString()),
        )

        assertThat(fulfillmentShipmentToken).isEqualTo(savedBoxToken)
        transactor.callReplicaReadOnly { session ->
            val requestItemToken = FulfillmentRequestQueries
                .findByToken(session, fulfillmentRequestToken)
                .getFulfillmentRequestItems()
                .single()
                .token
            val fulfillmentShipment = FulfillmentShipmentQueries
                .findByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .single()
            with(fulfillmentShipment) {
                assertThat(token).isEqualTo(savedBoxToken)
                assertThat(shipmentToken)
                    .isEqualTo(backendShipmentFulfillmentClient.getCreatedShipmentTokens(fulfillmentOrderToken).single())
                assertThat(trackingCode).isEqualTo("TRACK123")
                assertThat(carrier).isEqualTo("UPS")
                assertThat(fulfillmentCost).isEqualToUSD(15_00L)
            }
            with(fulfillmentShipment.getFulfillmentShipmentItems().single()) {
                assertThat(fulfillmentRequestItemToken).isEqualTo(requestItemToken)
                assertThat(quantity).isEqualTo(3L)
            }
        }
    }

    @Test
    fun `throws when a saved box belongs to another fulfillment request`() {
        val otherFulfillmentRequestToken = createFulfillmentRequestWithItem()
        val savedBoxToken = fulfillmentShipmentDbSeeder.seedUnlinked(
            fulfillmentRequestToken = otherFulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-saved",
        )
        val fulfillmentRequestToken = createFulfillmentRequestWithItem()

        assertThatThrownBy {
            createFulfillmentShipment(
                fulfillmentRequestToken = fulfillmentRequestToken,
                externalShipmentId = "shipbob-shipment-saved",
            )
        }.isIllegalStateException(
            "Unlinked fulfillment shipment ${savedBoxToken.id} for SHIPBOB shipment shipbob-shipment-saved " +
                "belongs to fulfillment request ${otherFulfillmentRequestToken.id}, not ${fulfillmentRequestToken.id}",
        )
        transactor.callReplicaReadOnly { session ->
            assertThat(FulfillmentShipmentQueries.findByToken(session, savedBoxToken).isLinked).isFalse()
        }
    }

    @Test
    fun `findShipmentTokenByVendorAndExternalShipmentId returns null for a saved box`() {
        fulfillmentShipmentDbSeeder.seedUnlinked(
            fulfillmentRequestToken = createFulfillmentRequestWithItem(),
            externalShipmentId = "shipbob-shipment-saved",
        )

        assertThat(
            fulfillmentShipmentEventsService.findShipmentTokenByVendorAndExternalShipmentId(
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalShipmentId = "shipbob-shipment-saved",
            ),
        ).isNull()
    }

    @Test
    fun `same product can appear in multiple shipments`() {
        val fulfillmentRequestToken = createFulfillmentRequestWithItem()

        val firstFulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-first",
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 2),
            ),
        )

        val secondFulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-second",
            trackingNumber = "TRACK456",
            carrier = "UPS",
            fulfillmentPrice = moneyOf(1500, CurrencyUnit.USD.toString()),
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 1),
            ),
        )

        assertThat(firstFulfillmentShipmentToken).isNotEqualTo(secondFulfillmentShipmentToken)

        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentShipments = FulfillmentShipmentQueries.findByFulfillmentRequestToken(
                session,
                fulfillmentRequestToken,
            )
            assertThat(dbFulfillmentShipments).hasSize(2)

            val firstFulfillmentShipmentItems = dbFulfillmentShipments.single { it.token == firstFulfillmentShipmentToken }
                .getFulfillmentShipmentItems()
            assertThat(firstFulfillmentShipmentItems.single().quantity).isEqualTo(2L)

            val secondFulfillmentShipmentItems = dbFulfillmentShipments.single { it.token == secondFulfillmentShipmentToken }
                .getFulfillmentShipmentItems()
            assertThat(secondFulfillmentShipmentItems.single().quantity).isEqualTo(1L)
        }
    }

    @Test
    fun `filters out existing shipment tokens when creating new fulfillment shipment`() {
        val fulfillmentRequestToken = createFulfillmentRequestWithItem()

        val firstFulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-1",
        )
        val secondFulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-2",
            trackingNumber = "TRACK456",
        )

        assertThat(firstFulfillmentShipmentToken).isNotEqualTo(secondFulfillmentShipmentToken)

        val thirdFulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-3",
            trackingNumber = "TRACK789",
            carrier = "UPS",
        )

        assertThat(thirdFulfillmentShipmentToken).isNotEqualTo(firstFulfillmentShipmentToken)
        assertThat(thirdFulfillmentShipmentToken).isNotEqualTo(secondFulfillmentShipmentToken)

        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentShipments = FulfillmentShipmentQueries.findByFulfillmentRequestToken(
                session,
                fulfillmentRequestToken,
            )
            assertThat(dbFulfillmentShipments).hasSize(3)
            assertThat(dbFulfillmentShipments.map { it.token })
                .containsExactlyInAnyOrder(firstFulfillmentShipmentToken, secondFulfillmentShipmentToken, thirdFulfillmentShipmentToken)
        }
    }

    @Test
    fun `stores the first shipment token on the box record when the backend returns one per brand order`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        backendShipmentFulfillmentClient.setBrandOrderCount(fulfillmentOrderToken, 2)
        val fulfillmentRequestToken = createFulfillmentRequestWithItem(
            fulfillmentOrderToken = fulfillmentOrderToken,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
        )

        val fulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-1",
        )

        val createdShipmentTokens = backendShipmentFulfillmentClient.getCreatedShipmentTokens(fulfillmentOrderToken)
        assertThat(createdShipmentTokens).hasSize(2)
        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentShipment = FulfillmentShipmentQueries
                .findByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .single()
            assertThat(dbFulfillmentShipment.token).isEqualTo(fulfillmentShipmentToken)
            assertThat(dbFulfillmentShipment.shipmentToken).isEqualTo(createdShipmentTokens.first())
        }
    }

    @Test
    fun `throws when a single-brand box gets more than one new shipment token`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        backendShipmentFulfillmentClient.setBrandOrderCount(fulfillmentOrderToken, 2)
        val fulfillmentRequestToken = createFulfillmentRequestWithItem(
            fulfillmentOrderToken = fulfillmentOrderToken,
            sourceOrderReferenceId = Token.generate<BRAND_ORDER>().id,
        )

        assertThatThrownBy {
            createFulfillmentShipment(
                fulfillmentRequestToken = fulfillmentRequestToken,
                externalShipmentId = "shipbob-shipment-1",
            )
        }.isIllegalStateException(
            "Expected exactly one new shipment token but found 2 for fulfillment request: $fulfillmentRequestToken",
        )
    }

    @Test
    fun `stores each box's own first shipment token when a combined order ships in two boxes`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        backendShipmentFulfillmentClient.setBrandOrderCount(fulfillmentOrderToken, 2)
        val fulfillmentRequestToken = createFulfillmentRequestWithItem(
            fulfillmentOrderToken = fulfillmentOrderToken,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
        )

        val firstBoxToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-1",
        )
        val secondBoxToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-2",
            trackingNumber = "TRACK456",
        )

        val createdShipmentTokens = backendShipmentFulfillmentClient.getCreatedShipmentTokens(fulfillmentOrderToken)
        assertThat(createdShipmentTokens).hasSize(4)
        transactor.callReplicaReadOnly { session ->
            val shipmentTokensByBoxToken = FulfillmentShipmentQueries
                .findByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .associate { it.token to it.shipmentToken }
            assertThat(shipmentTokensByBoxToken).containsOnly(
                entry(firstBoxToken, createdShipmentTokens[0]),
                entry(secondBoxToken, createdShipmentTokens[2]),
            )
        }
    }

    @Test
    fun `leaves a box already linked to another fulfillment request out of the one backend call`() {
        createFulfillmentShipment(
            fulfillmentRequestToken = createFulfillmentRequestWithItem(),
            externalShipmentId = "shipbob-shipment-1",
            trackingNumber = "TRACK123",
        )
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()

        fulfillmentShipmentEventsService.createBackendShipments(
            fulfillmentOrderToken = fulfillmentOrderToken,
            fulfillmentRequestToken = createFulfillmentRequestWithItem(),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            fulfillmentShipments = listOf(
                shippedFulfillmentShipment(externalShipmentId = "shipbob-shipment-1", trackingNumber = "TRACK123"),
                shippedFulfillmentShipment(externalShipmentId = "shipbob-shipment-2", trackingNumber = "TRACK456"),
            ),
        )

        assertThat(backendShipmentFulfillmentClient.getCreateShipmentsCalls(fulfillmentOrderToken).map { it.trackingNumbers })
            .containsExactly(listOf("TRACK456"))
    }

    @Test
    fun `forwards distinct product option tokens per box to backend shipment creation`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequestWithItem(
            fulfillmentOrderToken = fulfillmentOrderToken,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken1, quantity = 3, itemType = FulfillmentRequestItemType.REGULAR),
                ParsedFulfillmentItem(productOptionToken = productOptionToken1, quantity = 1, itemType = FulfillmentRequestItemType.TESTER),
                ParsedFulfillmentItem(productOptionToken = productOptionToken2, quantity = 2, itemType = FulfillmentRequestItemType.REGULAR),
            ),
        )
        val box = shippedFulfillmentShipment(
            externalShipmentId = "shipbob-shipment-1",
            trackingNumber = "TRACK123",
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 3, itemType = FulfillmentRequestItemType.REGULAR),
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 1, itemType = FulfillmentRequestItemType.TESTER),
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken2, quantity = 2, itemType = FulfillmentRequestItemType.REGULAR),
            ),
        )

        fulfillmentShipmentEventsService.createBackendShipments(
            fulfillmentOrderToken = fulfillmentOrderToken,
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            fulfillmentShipments = listOf(box),
        )
        fulfillmentShipmentEventsService.createFulfillmentShipmentAndLinkRelatedEntities(
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            shipment = box,
        )

        val expectedOptions = listOf(listOf(productOptionToken1.id, productOptionToken2.id))
        assertThat(
            backendShipmentFulfillmentClient.getCreateShipmentsCalls(fulfillmentOrderToken)
                .map { call -> call.shipmentsForFulfillment.map { it.productOptionTokens } },
        ).containsExactly(expectedOptions, expectedOptions)
    }

    @Test
    fun `links pack shipment and expands recipe for backend when the prepack vendor match is soft-deleted`() {
        val productToken = Token.generate<PRODUCT>()
        val prepackVendorMatchToken = seedPrepackVendorMatch(productToken = productToken)
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequestWithItem(
            fulfillmentOrderToken = fulfillmentOrderToken,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
            fulfillmentItems = prepackFulfillmentItems(productToken),
        )
        transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.delete(
                session,
                FulfillmentProductVendorMatchesQueries.findByToken(session, prepackVendorMatchToken),
            )
        }
        val box = shippedFulfillmentShipment(
            externalShipmentId = "shipbob-pack-1",
            trackingNumber = "TRACK-PACK",
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(prepackVendorMatchToken = prepackVendorMatchToken, quantity = 2),
            ),
        )

        fulfillmentShipmentEventsService.createBackendShipments(
            fulfillmentOrderToken = fulfillmentOrderToken,
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            fulfillmentShipments = listOf(box),
        )
        val fulfillmentShipmentToken = fulfillmentShipmentEventsService.createFulfillmentShipmentAndLinkRelatedEntities(
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            shipment = box,
        )

        assertThat(backendShipmentFulfillmentClient.getCreateShipmentsCalls(fulfillmentOrderToken)).hasSize(2)
        assertBackendShipmentOptionTokens(fulfillmentOrderToken, listOf(productOptionToken1, productOptionToken2))
        assertShipmentLinkedToSinglePackRequestItem(fulfillmentRequestToken, fulfillmentShipmentToken)
    }

    @Test
    fun `links pack and loose products in one shipment and lists each option token once for backend`() {
        val productToken = Token.generate<PRODUCT>()
        val prepackVendorMatchToken = seedPrepackVendorMatch(productToken = productToken)
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequestWithItem(
            fulfillmentOrderToken = fulfillmentOrderToken,
            fulfillmentItems = prepackFulfillmentItems(productToken) +
                ParsedFulfillmentItem(productOptionToken = productOptionToken2, quantity = 5),
        )

        val fulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-pack-and-loose",
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(prepackVendorMatchToken = prepackVendorMatchToken, quantity = 2),
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken2, quantity = 5),
            ),
        )

        assertBackendShipmentOptionTokens(fulfillmentOrderToken, listOf(productOptionToken1, productOptionToken2))

        transactor.callReplicaReadOnly { session ->
            val requestItemTokenByVendorMatch = FulfillmentRequestQueries
                .findByToken(session, fulfillmentRequestToken)
                .getFulfillmentRequestItems()
                .associate { it.fulfillmentProductVendorMatchToken to it.token }
            val quantityByRequestItemToken = FulfillmentShipmentQueries
                .findByToken(session, fulfillmentShipmentToken)
                .getFulfillmentShipmentItems()
                .associate { it.fulfillmentRequestItemToken to it.quantity }
            assertThat(quantityByRequestItemToken).isEqualTo(
                mapOf(
                    requestItemTokenByVendorMatch.getValue(prepackVendorMatchToken) to 2L,
                    requestItemTokenByVendorMatch.getValue(vendorMatchToken2) to 5L,
                ),
            )
        }
    }

    @Test
    fun `skips a pack with no prepack recipe and still links and sends the loose products`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequestWithItem(fulfillmentOrderToken = fulfillmentOrderToken)

        createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-pack-missing-recipe",
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(
                    prepackVendorMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>(),
                    quantity = 2,
                ),
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 3),
            ),
        )

        assertThat(
            TestErrorAppender.takeLastMessagesContaining("Skipping shipped prepack with no prepack recipe"),
        ).hasSize(1)
        assertThat(
            TestErrorAppender
                .takeLastMessagesContaining("Skipping shipped product with no matching fulfillment request item"),
        ).hasSize(1)
        assertBackendShipmentOptionTokens(fulfillmentOrderToken, listOf(productOptionToken1))
    }

    @Test
    fun `throws and makes no backend call when a shipment has only packs without a prepack recipe`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequestWithItem(fulfillmentOrderToken = fulfillmentOrderToken)

        assertThatThrownBy {
            createFulfillmentShipment(
                fulfillmentRequestToken = fulfillmentRequestToken,
                externalShipmentId = "shipbob-pack-only",
                shippedProducts = listOf(
                    ShippedFulfillmentProductIdentifier(
                        prepackVendorMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>(),
                        quantity = 2,
                    ),
                ),
            )
        }.isIllegalStateException(
            "Shipment shipbob-pack-only has no product option tokens, so it cannot be matched to brand orders.",
        )
        assertThat(
            TestErrorAppender.takeLastMessagesContaining("Skipping shipped prepack with no prepack recipe"),
        ).hasSize(1)
        assertThat(backendShipmentFulfillmentClient.getCreateShipmentsCalls(fulfillmentOrderToken)).isEmpty()
    }

    @Test
    fun `makes no backend call when every box is already linked to another fulfillment request`() {
        createFulfillmentShipment(
            fulfillmentRequestToken = createFulfillmentRequestWithItem(),
            externalShipmentId = "shipbob-shipment-1",
            trackingNumber = "TRACK123",
        )
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()

        fulfillmentShipmentEventsService.createBackendShipments(
            fulfillmentOrderToken = fulfillmentOrderToken,
            fulfillmentRequestToken = createFulfillmentRequestWithItem(),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            fulfillmentShipments = listOf(
                shippedFulfillmentShipment(externalShipmentId = "shipbob-shipment-1", trackingNumber = "TRACK123"),
            ),
        )

        assertThat(backendShipmentFulfillmentClient.getCreateShipmentsCalls(fulfillmentOrderToken)).isEmpty()
    }

    @Test
    fun `sends every saved box of a batched order in one backend call`() {
        val fulfillmentRequestToken = createFulfillmentRequestWithItem()
        fulfillmentShipmentDbSeeder.seedUnlinked(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-1",
            trackingCode = "TRACK123",
        )
        fulfillmentShipmentDbSeeder.seedUnlinked(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-2",
            trackingCode = "TRACK456",
        )
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()

        fulfillmentShipmentEventsService.createBackendShipments(
            fulfillmentOrderToken = fulfillmentOrderToken,
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            fulfillmentShipments = listOf(
                shippedFulfillmentShipment(externalShipmentId = "shipbob-shipment-1", trackingNumber = "TRACK123"),
                shippedFulfillmentShipment(externalShipmentId = "shipbob-shipment-2", trackingNumber = "TRACK456"),
            ),
        )

        assertThat(backendShipmentFulfillmentClient.getCreateShipmentsCalls(fulfillmentOrderToken).map { it.trackingNumbers })
            .containsExactly(listOf("TRACK123", "TRACK456"))
    }

    @Test
    fun `sends a saved box but leaves out a linked box in the one backend call`() {
        val fulfillmentRequestToken = createFulfillmentRequestWithItem()
        fulfillmentShipmentDbSeeder.seedLinked(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-1",
        )
        fulfillmentShipmentDbSeeder.seedUnlinked(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-2",
            trackingCode = "TRACK456",
        )
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()

        fulfillmentShipmentEventsService.createBackendShipments(
            fulfillmentOrderToken = fulfillmentOrderToken,
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            fulfillmentShipments = listOf(
                shippedFulfillmentShipment(externalShipmentId = "shipbob-shipment-1", trackingNumber = "TRACK123"),
                shippedFulfillmentShipment(externalShipmentId = "shipbob-shipment-2", trackingNumber = "TRACK456"),
            ),
        )

        assertThat(backendShipmentFulfillmentClient.getCreateShipmentsCalls(fulfillmentOrderToken).map { it.trackingNumbers })
            .containsExactly(listOf("TRACK456"))
    }

    @Test
    fun `leaves a saved box owned by another fulfillment request out of the one backend call`() {
        fulfillmentShipmentDbSeeder.seedUnlinked(
            fulfillmentRequestToken = createFulfillmentRequestWithItem(),
            externalShipmentId = "shipbob-shipment-1",
            trackingCode = "TRACK123",
        )
        val fulfillmentRequestToken = createFulfillmentRequestWithItem()
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()

        fulfillmentShipmentEventsService.createBackendShipments(
            fulfillmentOrderToken = fulfillmentOrderToken,
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            fulfillmentShipments = listOf(
                shippedFulfillmentShipment(externalShipmentId = "shipbob-shipment-1", trackingNumber = "TRACK123"),
                shippedFulfillmentShipment(externalShipmentId = "shipbob-shipment-2", trackingNumber = "TRACK456"),
            ),
        )

        assertThat(backendShipmentFulfillmentClient.getCreateShipmentsCalls(fulfillmentOrderToken).map { it.trackingNumbers })
            .containsExactly(listOf("TRACK456"))
    }

    @Test
    fun `advanceToDelivered transitions fulfillment shipment status to delivered and calls backend`() {
        val fulfillmentRequestToken = createFulfillmentRequestWithItem()

        val fulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-deliver",
        )

        val expectedShipmentToken = transactor.callReplicaReadOnly { session ->
            FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken).shipmentToken
        }

        val deliveredAt = clock.currentDateTime()
        fulfillmentShipmentEventsService.advanceToDelivered(fulfillmentShipmentToken, deliveredAt = deliveredAt)

        transactor.callReplicaReadOnly { session ->
            val fulfillmentShipment = FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken)
            assertThat(fulfillmentShipment.fulfillmentShipmentStatus)
                .isEqualTo(FulfillmentShipmentStatus.DELIVERED)
        }

        with(backendShipmentFulfillmentClient.getUpdateTrackingStatusCalls().single()) {
            assertThat(shipmentToken).isEqualTo(expectedShipmentToken)
            assertThat(trackingStatus).isEqualTo(ShipmentState.State.DELIVERED)
            assertThat(eventTimestamp).isEqualTo(deliveredAt.millis)
        }
    }

    @Test
    fun `advanceToDelivered calls backend even when fulfillmentShipment marked as delivered`() {
        val fulfillmentRequestToken = createFulfillmentRequestWithItem()

        val fulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-deliver-twice",
        )
        val deliveredAt = clock.currentDateTime()
        // Simulating a retry of the webhook in case backend call to update DbShipment fails
        fulfillmentShipmentEventsService.advanceToDelivered(fulfillmentShipmentToken, deliveredAt = deliveredAt)
        fulfillmentShipmentEventsService.advanceToDelivered(fulfillmentShipmentToken, deliveredAt = deliveredAt)

        assertThat(backendShipmentFulfillmentClient.getUpdateTrackingStatusCalls()).hasSize(2)
    }

    @Test
    fun `advanceToDelivered throws for a saved box with no shipment yet`() {
        val savedBoxToken = fulfillmentShipmentDbSeeder.seedUnlinked(
            fulfillmentRequestToken = createFulfillmentRequestWithItem(),
            externalShipmentId = "shipbob-shipment-saved",
        )

        assertThatThrownBy {
            fulfillmentShipmentEventsService.advanceToDelivered(savedBoxToken, deliveredAt = clock.currentDateTime())
        }.isIllegalStateException("Fulfillment shipment ${savedBoxToken.id} is not linked to a shipment yet")
        assertThat(backendShipmentFulfillmentClient.getUpdateTrackingStatusCalls()).isEmpty()
    }

    @Test
    fun `only regular request item gets shipment item when only regular product ships`() {
        val fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = Token.generate(),
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime(),
            totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken1, quantity = 6, itemType = FulfillmentRequestItemType.REGULAR),
                ParsedFulfillmentItem(productOptionToken = productOptionToken1, quantity = 1, itemType = FulfillmentRequestItemType.TESTER),
            ),
            sourceOrderReferenceId = null,
            recipientName = "Test Recipient",
        )

        val fulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-regular-only",
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 6),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentShipment = FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken)
            val fulfillmentShipmentItems = dbFulfillmentShipment.getFulfillmentShipmentItems()

            assertThat(fulfillmentShipmentItems).hasSize(1)
            assertThat(fulfillmentShipmentItems.single().quantity).isEqualTo(6L)

            val fulfillmentRequestItems = FulfillmentRequestQueries
                .findByToken(session, fulfillmentRequestToken)
                .getFulfillmentRequestItems()
            val regularItem = fulfillmentRequestItems.single { it.itemType == FulfillmentRequestItemType.REGULAR }
            assertThat(fulfillmentShipmentItems.single().fulfillmentRequestItemToken)
                .isEqualTo(regularItem.token)
        }
    }

    @Test
    fun `mixed shipment links both regular and tester products to correct request items`() {
        val fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = Token.generate(),
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime(),
            totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken1, quantity = 6, itemType = FulfillmentRequestItemType.REGULAR),
                ParsedFulfillmentItem(productOptionToken = productOptionToken1, quantity = 1, itemType = FulfillmentRequestItemType.TESTER),
            ),
            sourceOrderReferenceId = null,
            recipientName = "Test Recipient",
        )

        val fulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-mixed",
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 6, itemType = FulfillmentRequestItemType.REGULAR),
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 1, itemType = FulfillmentRequestItemType.TESTER),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val fulfillmentShipmentItems = FulfillmentShipmentQueries
                .findByToken(session, fulfillmentShipmentToken)
                .getFulfillmentShipmentItems()

            assertThat(fulfillmentShipmentItems).hasSize(2)

            val fulfillmentRequestItems = FulfillmentRequestQueries
                .findByToken(session, fulfillmentRequestToken)
                .getFulfillmentRequestItems()
            val regularRequestItem = fulfillmentRequestItems.single { it.itemType == FulfillmentRequestItemType.REGULAR }
            val testerRequestItem = fulfillmentRequestItems.single { it.itemType == FulfillmentRequestItemType.TESTER }

            val regularShipmentItem = fulfillmentShipmentItems.single { it.fulfillmentRequestItemToken == regularRequestItem.token }
            assertThat(regularShipmentItem.quantity).isEqualTo(6L)

            val testerShipmentItem = fulfillmentShipmentItems.single { it.fulfillmentRequestItemToken == testerRequestItem.token }
            assertThat(testerShipmentItem.quantity).isEqualTo(1L)
        }
    }

    @Test
    fun `tester-only shipment creates shipment linked to tester request item`() {
        val fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = Token.generate(),
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime(),
            totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = productOptionToken1, quantity = 6, itemType = FulfillmentRequestItemType.REGULAR),
                ParsedFulfillmentItem(productOptionToken = productOptionToken1, quantity = 1, itemType = FulfillmentRequestItemType.TESTER),
            ),
            sourceOrderReferenceId = null,
            recipientName = "Test Recipient",
        )

        val fulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-tester-only",
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 1, itemType = FulfillmentRequestItemType.TESTER),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentShipment = FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken)
            assertThat(dbFulfillmentShipment.externalShipmentId).isEqualTo("shipbob-shipment-tester-only")

            val fulfillmentShipmentItems = dbFulfillmentShipment.getFulfillmentShipmentItems()
            assertThat(fulfillmentShipmentItems).hasSize(1)
            assertThat(fulfillmentShipmentItems.single().quantity).isEqualTo(1L)

            val fulfillmentRequestItems = FulfillmentRequestQueries
                .findByToken(session, fulfillmentRequestToken)
                .getFulfillmentRequestItems()
            val testerRequestItem = fulfillmentRequestItems.single { it.itemType == FulfillmentRequestItemType.TESTER }
            assertThat(fulfillmentShipmentItems.single().fulfillmentRequestItemToken)
                .isEqualTo(testerRequestItem.token)
        }
    }

    @Test
    fun `skips shipped product with no vendor match and creates shipment for matched products`() {
        val fulfillmentRequestToken = createFulfillmentRequestWithItem()
        val nonExistentProductOptionToken = Token.generate<PRODUCT_OPTION>()

        val fulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-partial",
            trackingNumber = "TRACK789",
            carrier = "USPS",
            fulfillmentPrice = moneyOf(800, CurrencyUnit.USD.toString()),
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 3),
                ShippedFulfillmentProductIdentifier(productOptionToken = nonExistentProductOptionToken, quantity = 2),
            ),
        )

        assertThat(
            TestErrorAppender
                .takeLastMessagesContaining("Skipping shipped product with no vendor match"),
        )
            .hasSize(1)

        assertThat(
            fulfillmentShipmentEventsService.findShipmentTokenByVendorAndExternalShipmentId(
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalShipmentId = "shipbob-shipment-partial",
            ),
        ).isEqualTo(fulfillmentShipmentToken)

        transactor.callReplicaReadOnly { session ->
            val fulfillmentRequestItem = FulfillmentRequestQueries
                .findByToken(session, fulfillmentRequestToken)
                .getFulfillmentRequestItems()
                .single()

            val dbFulfillmentShipment = FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken)
            assertThat(dbFulfillmentShipment.fulfillmentShipmentStatus)
                .isEqualTo(FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP)
            assertThat(dbFulfillmentShipment.trackingCode).isEqualTo("TRACK789")
            assertThat(dbFulfillmentShipment.carrier).isEqualTo("USPS")

            val shipmentItems = dbFulfillmentShipment.getFulfillmentShipmentItems()
            with(shipmentItems.single()) {
                assertThat(quantity).isEqualTo(3L)
                assertThat(fulfillmentRequestItemToken).isEqualTo(fulfillmentRequestItem.token)
            }
        }
    }

    @Test
    fun `skips shipped product with no matching fulfillment request item`() {
        val fulfillmentRequestToken = createFulfillmentRequestWithItem()

        val fulfillmentShipmentToken = createFulfillmentShipment(
            fulfillmentRequestToken = fulfillmentRequestToken,
            externalShipmentId = "shipbob-shipment-extra-product",
            trackingNumber = "TRACK789",
            carrier = "USPS",
            fulfillmentPrice = moneyOf(800, CurrencyUnit.USD.toString()),
            shippedProducts = listOf(
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 3),
                ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken2, quantity = 1),
            ),
        )

        assertThat(
            TestErrorAppender
                .takeLastMessagesContaining("Skipping shipped product with no matching fulfillment request item"),
        )
            .hasSize(1)

        assertThat(
            fulfillmentShipmentEventsService.findShipmentTokenByVendorAndExternalShipmentId(
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalShipmentId = "shipbob-shipment-extra-product",
            ),
        ).isEqualTo(fulfillmentShipmentToken)

        transactor.callReplicaReadOnly { session ->
            val fulfillmentRequestItem = FulfillmentRequestQueries
                .findByToken(session, fulfillmentRequestToken)
                .getFulfillmentRequestItems()
                .single()

            val dbFulfillmentShipment = FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken)
            assertThat(dbFulfillmentShipment.fulfillmentShipmentStatus)
                .isEqualTo(FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP)
            assertThat(dbFulfillmentShipment.trackingCode).isEqualTo("TRACK789")
            assertThat(dbFulfillmentShipment.carrier).isEqualTo("USPS")

            val shipmentItems = dbFulfillmentShipment.getFulfillmentShipmentItems()
            with(shipmentItems.single()) {
                assertThat(quantity).isEqualTo(3L)
                assertThat(fulfillmentRequestItemToken).isEqualTo(fulfillmentRequestItem.token)
            }
        }
    }

    private fun createFulfillmentRequestWithItem(
        recipientName: String = "Test Recipient",
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER> = Token.generate(),
        sourceOrderReferenceId: String? = null,
        fulfillmentItems: List<ParsedFulfillmentItem> = listOf(
            ParsedFulfillmentItem(productOptionToken = productOptionToken1, quantity = 3),
        ),
    ): Token<FULFILLMENT_REQUEST> {
        return fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = fulfillmentOrderToken,
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = clock.currentDateTime(),
            totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
            fulfillmentItems = fulfillmentItems,
            sourceOrderReferenceId = sourceOrderReferenceId,
            recipientName = recipientName,
        )
    }

    private fun seedPrepackVendorMatch(productToken: Token<PRODUCT>): Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES> {
        return fulfillmentProductVendorMatchDbSeeder.seed(
            vendorInventoryId = "vendor-prepack-inventory-${productToken.id}",
            productToken = productToken,
            prepackRecipe = PrepackRecipe(mapOf(productOptionToken1 to 3L, productOptionToken2 to 1L)),
        )
    }

    private fun prepackFulfillmentItems(productToken: Token<PRODUCT>): List<ParsedFulfillmentItem> {
        val productCollectionToken = Token.generate<PREPACK>()
        return listOf(
            ParsedFulfillmentItem(
                productOptionToken = productOptionToken1,
                quantity = 6,
                productCollectionToken = productCollectionToken,
                productToken = productToken,
            ),
            ParsedFulfillmentItem(
                productOptionToken = productOptionToken2,
                quantity = 2,
                productCollectionToken = productCollectionToken,
                productToken = productToken,
            ),
        )
    }

    private fun assertShipmentLinkedToSinglePackRequestItem(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>,
    ) {
        transactor.callReplicaReadOnly { session ->
            val packRequestItem = FulfillmentRequestQueries
                .findByToken(session, fulfillmentRequestToken)
                .getFulfillmentRequestItems()
                .single()
            val fulfillmentShipmentItem = FulfillmentShipmentQueries
                .findByToken(session, fulfillmentShipmentToken)
                .getFulfillmentShipmentItems()
                .single()
            with(fulfillmentShipmentItem) {
                assertThat(fulfillmentRequestItemToken).isEqualTo(packRequestItem.token)
                assertThat(quantity).isEqualTo(2L)
            }
        }
    }

    private fun assertBackendShipmentOptionTokens(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        expectedOptionTokens: List<Token<PRODUCT_OPTION>>,
    ) {
        assertThat(backendShipmentFulfillmentClient.getCreateShipmentsCalls(fulfillmentOrderToken))
            .isNotEmpty()
            .allSatisfy { call ->
                assertThat(call.shipmentsForFulfillment.single().productOptionTokens)
                    .containsExactlyInAnyOrderElementsOf(expectedOptionTokens.map { it.id })
            }
    }

    private fun createFulfillmentShipment(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        externalShipmentId: String,
        trackingNumber: String = "TRACK123",
        carrier: String = "FedEx",
        fulfillmentPrice: FaireMoney = moneyOf(1000, CurrencyUnit.USD.toString()),
        shippedProducts: List<ShippedFulfillmentProductIdentifier> = listOf(
            ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 3),
        ),
    ): Token<FULFILLMENT_SHIPMENT> {
        return fulfillmentShipmentEventsService.createFulfillmentShipmentAndLinkRelatedEntities(
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            shipment = shippedFulfillmentShipment(
                externalShipmentId = externalShipmentId,
                trackingNumber = trackingNumber,
                carrier = carrier,
                fulfillmentPrice = fulfillmentPrice,
                shippedProducts = shippedProducts,
            ),
        )
    }

    private fun shippedFulfillmentShipment(
        externalShipmentId: String,
        trackingNumber: String,
        carrier: String = "FedEx",
        fulfillmentPrice: FaireMoney = moneyOf(1000, CurrencyUnit.USD.toString()),
        shippedProducts: List<ShippedFulfillmentProductIdentifier> = listOf(
            ShippedFulfillmentProductIdentifier(productOptionToken = productOptionToken1, quantity = 3),
        ),
    ): ShippedFulfillmentShipment = ShippedFulfillmentShipment(
        externalShipmentId = externalShipmentId,
        trackingNumber = trackingNumber,
        carrier = carrier,
        fulfillmentPrice = fulfillmentPrice,
        shippedFulfillmentProductIdentifiers = shippedProducts,
    )
}
