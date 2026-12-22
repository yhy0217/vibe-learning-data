package com.faire.shop_integration.faire.brand

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.BrandOrder
import com.faire.retailers.internal_service.InternalBrandDiscount
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.retailers.internal_service.InternalShipment
import com.faire.shop_integration.faire.DbFaireAddress
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import org.assertj.core.api.Assertions.assertThat

internal object FaireBrandOrderPersistorTestAssertions {
    fun assertPersistedOrderEquals(
        transactor: Transactor,
        session: ReadSession,
        expectedOrder: InternalBrandOrder,
        assertAddress: Boolean = true,
        expectedNumDiscounts: Int = 1,
        expectedNumItems: Int = 1,
    ) {
        val dbOrder = FaireBrandOrderQueries.findByTokenOrNull(session, expectedOrder.token!!.toToken())!!

        with(dbOrder) {
            assertThat(token).isEqualTo(expectedOrder.token?.toToken<BRAND_ORDER>())
            assertThat(createdAt.millis).isEqualTo(expectedOrder.createdAt)
            assertThat(updatedAt.millis).isEqualTo(expectedOrder.updatedAt)
            assertThat(convertDbBrandOrderStateToInternalOrderState(state)).isEqualTo(expectedOrder.state)
            if (assertAddress) {
                assertAddressEquals(session, shippingAddress, expectedOrder.shippingAddress!!, expectedOrder.retailerName)
                assertAddressEquals(session, billingAddress, expectedOrder.billingAddress!!, expectedOrder.retailerName)
            }
            assertThat(expected_ship_date?.toEpochMilli()).isEqualTo(expectedOrder.expectedShipDate)
            assertThat(requested_ship_date?.toEpochMilli()).isEqualTo(expectedOrder.requestedShipDate)
            if (expectedOrder.commission != null) {
                assertThat(commission_bps).isEqualTo(expectedOrder.commission!!.bps)
                assertThat(commission_cents).isEqualTo(expectedOrder.commission!!.amount?.amountCents)
            }
            assertThat(processing_at?.toEpochMilli()).isEqualTo(expectedOrder.processingAt)
            assertThat(token).isEqualTo(expectedOrder.token?.toToken<BRAND_ORDER>())
            assertThat(retailer_token).isEqualTo(expectedOrder.retailerToken?.toToken<RETAILER>())
            assertThat(retailer_first_name).isEqualTo(expectedOrder.customer!!.firstName)
            assertThat(retailer_last_name).isEqualTo(expectedOrder.customer!!.lastName)

            assertBrandOrderRetailerEmailAndPhoneNumberEquals(
                transactor = transactor,
                brandOrderToken = expectedOrder.token!!.toToken(),
                expectedEmail = expectedOrder.customer!!.email,
                expectedPhoneNumber = expectedOrder.customer!!.phoneNumber,
            )

            // assert order items are equal
            var index = 0
            val items = getItems(false)
            assertThat(items).hasSize(expectedNumItems)
            val sortedInternalOrderItems = expectedOrder.items.sortedBy { it.token }
            for (item in items.sortedBy { it.token }) {
                assertOrderItemEquals(session, item, sortedInternalOrderItems[index])
                index += 1
            }

            // assert discounts are equal
            index = 0
            val dbFaireDiscounts = getDiscounts(includeDeleted = false).sortedBy { it.token }
            assertThat(dbFaireDiscounts).hasSize(expectedNumDiscounts)
            val sortedExpectedOrderDiscounts = expectedOrder.discounts.sortedBy { it.token }
            for (dbFaireDiscount in dbFaireDiscounts) {
                assertDiscountEquals(session, dbFaireDiscount, sortedExpectedOrderDiscounts[index])
                index += 1
            }
        }
    }

    fun assertBrandOrderRetailerEmailAndPhoneNumberEquals(
        transactor: Transactor,
        brandOrderToken: Token<BRAND_ORDER>,
        expectedEmail: String?,
        expectedPhoneNumber: String?,
    ) {
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = FaireBrandOrderQueries.findByTokenOrNull(session, brandOrderToken)
            with(dbOrder!!) {
                assertThat(retailerEmail).isEqualTo(expectedEmail)
                assertThat(retailerPhoneNumber).isEqualTo(expectedPhoneNumber)
            }
        }
    }

    fun assertShipments(
        transactor: Transactor,
        brandOrderToken: Token<BRAND_ORDER>,
        expectedShipments: List<InternalShipment>,
    ) {
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbFaireBrandOrder = FaireBrandOrderQueries.findByTokenOrNull(
                session = session,
                token = brandOrderToken,
            )!!
            val actualShipments = dbFaireBrandOrder.getShipments(includeDeleted = false).map { dbShipment ->
                InternalShipment(
                    token = dbShipment.token.id,
                    trackingCode = dbShipment.trackingCode,
                    provider = dbShipment.provider,
                )
            }
            assertThat(actualShipments).containsExactlyInAnyOrderElementsOf(expectedShipments)
        }
    }

    fun assertOrderItemTaxEquals(
        session: ReadSession,
        actualOrderItemTax: DbFaireTaxItem,
        expectedOrderItemTax: InternalOrderItem.InternalTaxItem,
        expectedBrandOrderId: Id<DbFaireBrandOrder>,
        expectedBrandOrderItemId: Id<DbFaireBrandOrderItem>,
        expectedDeleted: Boolean = false,
    ) {
        val expectedInitialBrandOrderToken = expectedOrderItemTax.initialBrandOrderToken?.toToken<BRAND_ORDER>()
        val expectedCountry = if (expectedOrderItemTax.country != null) {
            Country.Companion.fromIsoCode(expectedOrderItemTax.country!!)
        } else {
            null
        }
        val expectedState = LegacyStateOrProvince.from(expectedOrderItemTax.state)
        with(actualOrderItemTax) {
            assertThat(initialBrandOrderToken).isEqualTo(expectedInitialBrandOrderToken)
            assertThat(faireBrandOrder!!.id).isEqualTo(expectedBrandOrderId)
            assertThat(faireBrandOrderItem!!.id).isEqualTo(expectedBrandOrderItemId)
            assertThat(taxType).isEqualTo(expectedOrderItemTax.taxType)
            assertThat(taxableItemType).isEqualTo(expectedOrderItemTax.taxableItemType)
            assertThat(name).isEqualTo(expectedOrderItemTax.name)
            assertThat(country).isEqualTo(expectedCountry)
            assertThat(state).isEqualTo(expectedState)
            assertThat(brandAmount).isEqualTo(expectedOrderItemTax.brandAmount)
            assertThat(retailerAmount).isEqualTo(expectedOrderItemTax.retailerAmount)
            assertThat(refundedAmountCents).isEqualTo(expectedOrderItemTax.refundedAmountCents)
            assertThat(adjustmentAmountCents).isEqualTo(expectedOrderItemTax.adjustmentAmountCents)
            assertThat(brandAdjustmentAmountMinor).isEqualTo(expectedOrderItemTax.brandAdjustmentAmountMinor)
            assertThat(taxRate).isEqualTo(expectedOrderItemTax.taxRate?.toBigDecimal())
            assertThat(informationalOnly).isEqualTo(expectedOrderItemTax.informationalOnly)
            assertThat(deleted).isEqualTo(expectedDeleted)
            assertThat(brandTaxTreatment).isEqualTo(expectedOrderItemTax.brandTaxTreatment)
        }
    }

    private fun assertAddressEquals(
        session: ReadSession,
        dbActualAddress: DbFaireAddress,
        expectedAddress: Address,
        companyName: String?,
    ) {
        with(dbActualAddress) {
            assertThat(name).isEqualTo(expectedAddress.name)
            assertThat(address1).isEqualTo(expectedAddress.address1)
            assertThat(address2).isEqualTo(expectedAddress.address2)
            assertThat(postal_code).isEqualTo(expectedAddress.postalCode)
            assertThat(city).isEqualTo(expectedAddress.city)
            assertThat(state).isEqualTo(expectedAddress.state)
            assertThat(country).isEqualTo(expectedAddress.country)
            assertThat(phone_number).isEqualTo(expectedAddress.phoneNumber)
            assertThat(companyName).isEqualTo(companyName)
        }
    }

    private fun assertOrderItemEquals(
        session: ReadSession,
        dbFaireBrandOrderItem: DbFaireBrandOrderItem,
        expectedOrderItem: InternalOrderItem,
    ) {
        val internalOrderItemCustomizations = dbFaireBrandOrderItem.getCustomizations(includeDeleted = false)
            .map { it.toInternalCustomization() }
        with(dbFaireBrandOrderItem) {
            assertThat(token).isEqualTo(expectedOrderItem.token?.toToken<ORDER_ITEM>())
            assertThat(faire_created_at.toEpochMilli()).isEqualTo(expectedOrderItem.createdAt)
            assertThat(faire_updated_at.toEpochMilli()).isEqualTo(expectedOrderItem.updatedAt)
            assertThat(brand_order.token).isEqualTo(expectedOrderItem.orderToken?.toToken<BRAND_ORDER>())
            assertThat(product_token).isEqualTo(expectedOrderItem.productToken?.toToken<PRODUCT>())
            assertThat(product_option_token).isEqualTo(expectedOrderItem.productOptionToken?.toToken<PRODUCT_OPTION>())
            assertThat(quantity).isEqualTo(expectedOrderItem.quantity)
            assertThat(sku).isEqualTo(expectedOrderItem.sku)
            assertThat(price.amountCents).isEqualTo(expectedOrderItem.brandPriceCents)
            assertThat(product_name).isEqualTo(expectedOrderItem.productName)
            assertThat(product_option_name).isEqualTo(expectedOrderItem.productOptionName)
            assertThat(includes_tester).isEqualTo(expectedOrderItem.includesTester)
            assertThat(testerPrice?.amountCents).isEqualTo(expectedOrderItem.testerPriceCents)
            assertThat(internalOrderItemCustomizations).containsExactlyInAnyOrder(
                *expectedOrderItem.customizations.toTypedArray(),
            )
        }
    }

    private fun assertDiscountEquals(
        session: ReadSession,
        dbActualDiscount: DbFaireDiscount,
        expectedDiscount: InternalBrandDiscount,
    ) {
        with(dbActualDiscount) {
            assertThat(token).isEqualTo(expectedDiscount.token?.toToken<BRAND_DISCOUNT>())
            assertThat(code).isEqualTo(expectedDiscount.code)
            assertThat(type).isEqualTo(expectedDiscount.type!!)
            assertThat(flatAmount?.amountCents).isEqualTo(expectedDiscount.amount?.amountCents)
            assertThat(percentage).isEqualTo(expectedDiscount.bps?.div(100.0))
            assertThat(includes_free_shipping).isEqualTo(expectedDiscount.includesFreeShipping)
        }
    }

    private fun convertDbBrandOrderStateToInternalOrderState(
        state: FaireBrandOrderExternalState,
    ): BrandOrder.State {
        return when (state) {
            FaireBrandOrderExternalState.NEW -> BrandOrder.State.NEW
            FaireBrandOrderExternalState.PROCESSING -> BrandOrder.State.PROCESSING
            FaireBrandOrderExternalState.PRE_TRANSIT -> BrandOrder.State.PROCESSING
            FaireBrandOrderExternalState.IN_TRANSIT -> BrandOrder.State.SHIPPED
            FaireBrandOrderExternalState.DELIVERED -> BrandOrder.State.DELIVERED
            FaireBrandOrderExternalState.CANCELED -> BrandOrder.State.CANCELED
            FaireBrandOrderExternalState.BACKORDERED -> BrandOrder.State.BACKORDERED
        }
    }

    private fun DbFaireBrandOrderItemCustomization.toInternalCustomization(): InternalOrderItem.Customization =
        InternalOrderItem.Customization(
            token = token.id,
            type = type,
            value_ = value,
            label = label,
            fileUrl = fileUrl,
        )
}
