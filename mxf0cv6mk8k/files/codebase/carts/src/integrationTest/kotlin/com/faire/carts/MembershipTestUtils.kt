package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.MEMBERSHIP
import com.faire.common.TokenType.RETAILER
import com.faire.core.money.moneyOf
import com.faire.proto.data.Membership
import com.faire.proto.data.Membership.ChargeInterval.MONTH
import com.faire.proto.data.Membership.State.CANCELED
import com.faire.proto.data.Membership.State.PAUSED
import com.faire.proto.data.MembershipBenefit
import com.faire.proto.data.MembershipBenefit.FreeDutyType.FREE_DUTY_SELECTED
import com.faire.proto.data.MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_SELECTED
import com.faire.proto.data.MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_SELECTED
import com.faire.retailers.MembershipEvent
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.InsiderCoreSetting
import com.faire.retailers.insider.MembershipEligibility
import com.faire.retailers.insider.MembershipEligibility.GBR_P1_1499_1000_90
import com.faire.retailers.insider.MembershipEligibility.GBR_P2_1499_0_90
import com.faire.retailers.insider.MembershipEligibility.NAM_V3_1999
import com.faire.retailers.insider.MembershipEligibility.NAM_V4_LOW
import com.faire.retailers.insider.MembershipEligibility.NOT_ELIGIBLE
import com.faire.retailers.insider.MembershipOption
import com.faire.retailers.insider.RealInsiderMemberships
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import com.faire.proto.currency.CurrencyUnit as ProtoCurrencyUnit

@Singleton
internal class MembershipTestUtils @Inject constructor(
    private val settingsMutator: SettingsMutator,
    private val testSetupHelper: TestSetupHelper,
    private val insiderEligibilityService: CoreInsiderEligibilityService,
) {

    fun configureAllMembershipBuckets(
        availableBucket: MembershipEligibility = NOT_ELIGIBLE,
    ) {
        configureRetailerV4Memberships(allMembershipsByName, availableBucket)
        configureRetailerV4MembershipsInExperiment(allMembershipsByName)
    }

    private fun configureRetailerV4MembershipsInExperiment(
        optionsMap: Map<MembershipEligibility, List<MembershipOption>>,
    ) {
        settingsMutator.writeSingleValue(InsiderCoreSetting.AVAILABLE_MEMBERSHIP_OPTIONS, optionsMap)
    }

    private fun configureRetailerV4Memberships(
        optionsMap: Map<MembershipEligibility, List<MembershipOption>>,
        @Suppress("UNUSED_PARAMETER") availableBucket: MembershipEligibility = NOT_ELIGIBLE,
    ) {
        settingsMutator.writeSingleValue(InsiderCoreSetting.AVAILABLE_MEMBERSHIP_OPTIONS, optionsMap)
    }

    fun grantMembershipEligibility(
        retailerToken: Token<RETAILER>,
        bucketCode: MembershipEligibility,
    ) {
        testSetupHelper.updateRetailer(retailerToken) { event ->
            event.copy(membershipEligibility = bucketCode.name)
        }
        insiderEligibilityService.invalidateCache(retailerToken)
    }

    fun configureSwitchToAvailableMembershipTable() {
        settingsMutator.writeConfiguration(InsiderCoreSetting.AVAILABLE_MEMBERSHIP_OPTIONS) {
            segments {
                default {
                    directValue = mapOf(
                        NAM_V4_LOW to listOf(namV41999LowMonthly),
                        MembershipEligibility.MOCK_EU to listOf(
                            mockEuMembership1999.copy(
                                subscriptionCost = moneyOf(19_99L, CurrencyUnit.GBP),
                                trialDuration = 14L,
                            ),
                        ),
                        MembershipEligibility.MOCK_GBR to listOf(
                            mockEuMembership1999.copy(
                                subscriptionCost = moneyOf(17_99L, CurrencyUnit.GBP),
                                trialDuration = 30L,
                            ),
                        ),
                        MembershipEligibility.MOCK_GBR_PROFITABILITY to listOf(
                            mockGBRProfitabilityMembership.copy(
                                subscriptionCost = moneyOf(19_99, CurrencyUnit.GBP),
                                trialDuration = 30L,
                            ),
                        ),
                        MembershipEligibility.MOCK_EU_LOW_DISCOUNT to listOf(
                            MembershipOption(
                                chargeInterval = Membership.ChargeInterval.MONTH,
                                subscriptionCost = moneyOf(19_99L, CurrencyUnit.GBP),
                                membershipVersion = 5L,
                                membershipBenefit = mockEuLowDiscountMembership.membershipBenefit,
                                trialDuration = 14L,
                                annualSubscriptionCost = moneyOf(13_49L, CurrencyUnit.GBP),
                            ),
                        ),
                    )
                }
            }
        }
    }

    fun enrollInInsider(
        retailerToken: Token<RETAILER>,
        bucketCode: MembershipEligibility,
        state: Membership.State = Membership.State.ACTIVE,
    ): MembershipEvent {
        grantMembershipEligibility(retailerToken, bucketCode)
        val membership = allMembershipsByName.getValue(bucketCode).first()
        val membershipBenefit = membership.membershipBenefit
        val membershipEvent = testSetupHelper.createMembership(
            retailerToken = retailerToken,
            freeDutyType = membershipBenefit.freeDutyType,
            xbFreeShippingType = membershipBenefit.xbFreeShippingType,
            localFreeShippingType = membershipBenefit.localFreeShippingType,
            discountBps = membershipBenefit.discountBps!!,
            membershipVersion = membership.membershipVersion,
            state = state,
        )
        // Updating memberships also bumps the retailer version on backend,
        // and we serialize memberships onto DbRetailerFlattened
        testSetupHelper.updateRetailer(retailerToken) { event -> event.copy(version = event.version + 1) }
        return membershipEvent
    }

    fun cancelMembership(
        retailerToken: Token<RETAILER>,
        membershipToken: Token<MEMBERSHIP>,
    ) {
        testSetupHelper.updateMembership(membershipToken) { event -> event.copy(state = CANCELED, active = false) }
        // Updating memberships also bumps the retailer version on backend,
        // and we serialize memberships onto DbRetailerFlattened
        testSetupHelper.updateRetailer(retailerToken) { event -> event.copy(version = event.version + 1) }
    }

    fun pauseMembership(
        retailerToken: Token<RETAILER>,
        membershipToken: Token<MEMBERSHIP>,
    ) {
        testSetupHelper.updateMembership(membershipToken) { event -> event.copy(state = PAUSED, active = false) }
        // Updating memberships also bumps the retailer version on backend,
        // and we serialize memberships onto DbRetailerFlattened
        testSetupHelper.updateRetailer(retailerToken) { event -> event.copy(version = event.version + 1) }
    }

    companion object {
        val MOCK_EU_BUCKET_NAME = MembershipEligibility.MOCK_EU
        val MOCK_GBR_BUCKET_NAME = MembershipEligibility.MOCK_GBR
        val MOCK_GBR_PROFITABILITY_BUCKET_NAME = MembershipEligibility.MOCK_GBR_PROFITABILITY
        val MOCK_EU_PROFITABILITY_BUCKET_NAME = MembershipEligibility.MOCK_EU_PROFITABILITY
        val MOCK_EU_LOW_DISCOUNT_BUCKET_NAME = MembershipEligibility.MOCK_EU_LOW_DISCOUNT
        val MOCK_V4_WITH_CROSS_BORDER_BENEFIT = MembershipEligibility.MOCK_V4_WITH_CROSS_BORDER_BENEFIT
        val MOCK_EU_LOCAL_ONLY_BUCKET_NAME = MembershipEligibility.MOCK_EU_LOCAL_ONLY

        val namV31999Monthly = MembershipOption(
            membershipEligibility = MembershipEligibility.NAM_V3_999,
            chargeInterval = Membership.ChargeInterval.MONTH,
            subscriptionCost = moneyOf(19_99L, CurrencyUnit.USD),
            membershipVersion = 3L,
            membershipBenefit = MembershipBenefit(
                localFreeShippingType = LOCAL_FREE_SHIPPING_SELECTED,
                xbFreeShippingType = XB_FREE_SHIPPING_SELECTED,
                freeDutyType = FREE_DUTY_SELECTED,
                discountBps = 0L,
            ),
            trialDuration = 30,
            annualSubscriptionCost = moneyOf(17_99L, CurrencyUnit.USD),
        )
        val namV41999LowMonthly = MembershipOption(
            membershipEligibility = NAM_V4_LOW,
            chargeInterval = Membership.ChargeInterval.MONTH,
            subscriptionCost = moneyOf(19_99L, CurrencyUnit.USD),
            membershipVersion = 4L,
            membershipBenefit = MembershipBenefit(
                localFreeShippingType = LOCAL_FREE_SHIPPING_SELECTED,
                xbFreeShippingType = XB_FREE_SHIPPING_SELECTED,
                freeDutyType = FREE_DUTY_SELECTED,
                discountBps = 0L,
            ),
            trialDuration = 30,
            annualSubscriptionCost = moneyOf(17_99L, CurrencyUnit.USD),
        )
        val mockEuMembership1999 = MembershipOption(
            membershipEligibility = GBR_P1_1499_1000_90,
            chargeInterval = MONTH,
            subscriptionCost = moneyOf(19_99L, CurrencyUnit.GBP),
            membershipVersion = 5L,
            membershipBenefit = MembershipBenefit(
                localFreeShippingType = MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_ALL,
                xbFreeShippingType = MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL,
                freeDutyType = MembershipBenefit.FreeDutyType.FREE_DUTY_ALL,
                discountBps = 1000L,
            ),
            trialDuration = 14L,
            annualSubscriptionCost = moneyOf(13_49L, CurrencyUnit.GBP),
        )
        val mockGBRMembership1799 = MembershipOption(
            membershipEligibility = GBR_P1_1499_1000_90,
            chargeInterval = MONTH,
            subscriptionCost = moneyOf(17_99L, CurrencyUnit.GBP),
            membershipVersion = 5L,
            membershipBenefit = MembershipBenefit(
                localFreeShippingType = MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_ALL,
                xbFreeShippingType = MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL,
                freeDutyType = MembershipBenefit.FreeDutyType.FREE_DUTY_ALL,
                discountBps = 1000L,
            ),
            trialDuration = 30L,
            annualSubscriptionCost = moneyOf(13_49L, CurrencyUnit.GBP),
        )
        val mockGBRProfitabilityMembership = MembershipOption(
            membershipEligibility = GBR_P2_1499_0_90,
            chargeInterval = MONTH,
            subscriptionCost = moneyOf(19_99, CurrencyUnit.GBP),
            membershipVersion = 6L,
            membershipBenefit = MembershipBenefit(
                localFreeShippingType = LOCAL_FREE_SHIPPING_SELECTED,
                xbFreeShippingType = XB_FREE_SHIPPING_SELECTED,
                freeDutyType = FREE_DUTY_SELECTED,
                discountBps = 0L,
            ),
            trialDuration = 30L,
            annualSubscriptionCost = moneyOf(13_49L, CurrencyUnit.GBP),
        )
        val mockEuLowDiscountMembership = MembershipOption(
            chargeInterval = Membership.ChargeInterval.MONTH,
            subscriptionCost = moneyOf(19_99L, CurrencyUnit.GBP),
            membershipVersion = 5L,
            membershipBenefit = MembershipBenefit(
                localFreeShippingType = MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_ALL,
                xbFreeShippingType = MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL,
                freeDutyType = MembershipBenefit.FreeDutyType.FREE_DUTY_ALL,
                discountBps = 500L,
            ),
            trialDuration = 14L,
            annualSubscriptionCost = moneyOf(13_49L, CurrencyUnit.GBP),
        )
        val mockV4XBBenefitsMembership = MembershipOption(
            chargeInterval = Membership.ChargeInterval.MONTH,
            subscriptionCost = moneyOf(19_99L, CurrencyUnit.USD),
            membershipVersion = 4L,
            membershipBenefit = MembershipBenefit(
                localFreeShippingType = LOCAL_FREE_SHIPPING_SELECTED,
                xbFreeShippingType = XB_FREE_SHIPPING_SELECTED,
                freeDutyType = FREE_DUTY_SELECTED,
                discountBps = 0L,
            ),
            trialDuration = 30L,
            annualSubscriptionCost = moneyOf(17_99L, CurrencyUnit.USD),
        )
        val mockEuLocalFreeShippingOnlyMembership = MembershipOption(
            chargeInterval = Membership.ChargeInterval.MONTH,
            subscriptionCost = moneyOf(19_99L, CurrencyUnit.GBP),
            membershipVersion = 5L,
            membershipBenefit = MembershipBenefit(
                localFreeShippingType = MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_ALL,
                xbFreeShippingType = null,
                freeDutyType = null,
                discountBps = 0L,
            ),
            trialDuration = 30L,
            annualSubscriptionCost = moneyOf(13_49L, CurrencyUnit.GBP),
        )
        val mockEUProfitabilityMembership = MembershipOption(
            chargeInterval = Membership.ChargeInterval.MONTH,
            subscriptionCost = moneyOf(19_99L, ProtoCurrencyUnit.GBP),
            membershipVersion = 6L,
            membershipBenefit = RealInsiderMemberships.profitabilityGBRBenefit,
            trialDuration = 90L,
            annualSubscriptionCost = moneyOf(13_49L, CurrencyUnit.GBP),
        )

        val allMembershipsByName: MutableMap<MembershipEligibility, List<MembershipOption>> = mutableMapOf(
            NOT_ELIGIBLE to listOf(),
            NAM_V3_1999 to listOf(namV31999Monthly),
            NAM_V4_LOW to listOf(namV41999LowMonthly),
            MOCK_EU_BUCKET_NAME to listOf(mockEuMembership1999),
            MOCK_GBR_BUCKET_NAME to listOf(mockGBRMembership1799),
            MOCK_GBR_PROFITABILITY_BUCKET_NAME to listOf(mockGBRProfitabilityMembership),
            MOCK_EU_PROFITABILITY_BUCKET_NAME to listOf(mockEUProfitabilityMembership),
            MOCK_EU_LOW_DISCOUNT_BUCKET_NAME to listOf(mockEuLowDiscountMembership),
            MOCK_V4_WITH_CROSS_BORDER_BENEFIT to listOf(mockV4XBBenefitsMembership),
            MOCK_EU_LOCAL_ONLY_BUCKET_NAME to listOf(mockEuLocalFreeShippingOnlyMembership),
        )
    }
}
