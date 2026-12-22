package com.faire.carts.faireFundedGuaranteedShipping

import com.faire.carts.persistence.CartsRetailerAccountQueries
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.Transactor
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import com.faire.shipments.faireFundedGuaranteedShipping.UpmarketPlusRetailerStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsFaireFundedGuaranteedShippingEligibilityCheckerDataLoader @Inject constructor(
    private val transactor: Transactor,
) : FaireFundedGuaranteedShippingEligibilityChecker.DataLoader {
    override fun getUpmarketPlusRetailerStatusByRetailerToken(
        retailerToken: Token<RETAILER>,
    ): UpmarketPlusRetailerStatus? {
        return transactor.callReplicaReadOnly { session ->
            CartsRetailerAccountQueries.getUpmarketPlusRetailerStatusByRetailerToken(session, retailerToken)?.let { status ->
                UpmarketPlusRetailerStatus(
                    isUpmarketPlusRetailer = status.isUpmarketPlusRetailer,
                    isCertificateOfInsuranceRequired = status.isCertificateOfInsuranceRequired,
                    emailDomain = status.emailDomain,
                    franchiseType = status.franchiseType,
                )
            }
        }
    }
}
