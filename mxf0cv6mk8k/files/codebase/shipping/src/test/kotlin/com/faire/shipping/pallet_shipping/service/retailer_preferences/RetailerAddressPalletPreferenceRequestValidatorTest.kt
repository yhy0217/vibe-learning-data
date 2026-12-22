package com.faire.shipping.pallet_shipping.service.retailer_preferences

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.RetailerPalletPreference.ACCEPTED
import com.faire.proto.data.RetailerPalletPreference.DECLINED
import com.faire.proto.data.RetailerPalletPreference.RETAILER_PALLET_PREFERENCE_UNKNOWN
import com.faire.proto.data.RetailerPalletPreference.UNCONFIRMED
import com.faire.proto.shipping.RetailerAddressPalletPreference
import com.faire.proto.shipping.RetailerAddressPalletPreferenceList
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class RetailerAddressPalletPreferenceRequestValidatorTest {

    @Test
    fun `allows distinct addresses with ACCEPTED or DECLINED`() {
        RetailerAddressPalletPreferenceRequestValidator.validate(
            RetailerAddressPalletPreferenceList(
                preferences = listOf(
                    RetailerAddressPalletPreference(addressToken = "a_1", preference = ACCEPTED),
                    RetailerAddressPalletPreference(addressToken = "a_2", preference = DECLINED),
                ),
            ),
        )
    }

    @Test
    fun `allows UNCONFIRMED with a promptedOrderToken`() {
        RetailerAddressPalletPreferenceRequestValidator.validate(
            RetailerAddressPalletPreferenceList(
                preferences = listOf(
                    RetailerAddressPalletPreference(
                        addressToken = "a_1",
                        preference = UNCONFIRMED,
                    ),
                ),
                promptedOrderToken = "o_1",
            ),
        )
    }

    @Test
    fun `rejects an empty request`() {
        assertThatThrownBy {
            RetailerAddressPalletPreferenceRequestValidator.validate(RetailerAddressPalletPreferenceList())
        }.isBadRequest("At least one pallet preference is required")
    }

    @Test
    fun `rejects an entry without a preference`() {
        assertThatThrownBy {
            RetailerAddressPalletPreferenceRequestValidator.validate(
                RetailerAddressPalletPreferenceList(
                    preferences = listOf(RetailerAddressPalletPreference(addressToken = "a_1")),
                ),
            )
        }.isBadRequest("Every pallet preference needs an addressToken and a preference")
    }

    @Test
    fun `rejects the unknown zero value`() {
        assertThatThrownBy {
            RetailerAddressPalletPreferenceRequestValidator.validate(
                RetailerAddressPalletPreferenceList(
                    preferences = listOf(
                        RetailerAddressPalletPreference(
                            addressToken = "a_1",
                            preference = RETAILER_PALLET_PREFERENCE_UNKNOWN,
                        ),
                    ),
                    promptedOrderToken = "o_1",
                ),
            )
        }.isBadRequest("A pallet preference must be ACCEPTED, DECLINED or UNCONFIRMED")
    }

    @Test
    fun `allows fifty addresses`() {
        RetailerAddressPalletPreferenceRequestValidator.validate(palletPreferencesFor(addressCount = 50))
    }

    @Test
    fun `rejects more than fifty addresses`() {
        assertThatThrownBy {
            RetailerAddressPalletPreferenceRequestValidator.validate(palletPreferencesFor(addressCount = 51))
        }.isBadRequest("At most 50 pallet preferences can be updated at once")
    }

    @Test
    fun `rejects duplicate address tokens`() {
        assertThatThrownBy {
            RetailerAddressPalletPreferenceRequestValidator.validate(
                RetailerAddressPalletPreferenceList(
                    preferences = listOf(
                        RetailerAddressPalletPreference(addressToken = "a_1", preference = ACCEPTED),
                        RetailerAddressPalletPreference(addressToken = "a_1", preference = DECLINED),
                    ),
                ),
            )
        }.isBadRequest("Duplicate addressToken found while updating pallet preferences")
    }

    @Test
    fun `rejects UNCONFIRMED without a promptedOrderToken`() {
        assertThatThrownBy {
            RetailerAddressPalletPreferenceRequestValidator.validate(
                RetailerAddressPalletPreferenceList(
                    preferences = listOf(
                        RetailerAddressPalletPreference(
                            addressToken = "a_1",
                            preference = UNCONFIRMED,
                        ),
                    ),
                ),
            )
        }.isBadRequest("An UNCONFIRMED pallet preference is a prompt dismissal and requires promptedOrderToken")
    }

    private fun palletPreferencesFor(addressCount: Int): RetailerAddressPalletPreferenceList {
        return RetailerAddressPalletPreferenceList(
            preferences = (1..addressCount).map { RetailerAddressPalletPreference(addressToken = "a_$it", preference = ACCEPTED) },
        )
    }
}
