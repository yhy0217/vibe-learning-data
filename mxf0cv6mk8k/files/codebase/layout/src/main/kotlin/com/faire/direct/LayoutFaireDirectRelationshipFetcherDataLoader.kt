package com.faire.direct

import com.faire.brand.crm.extensions.getNonFdLeadSources
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.email.EmailAddress
import com.faire.core.time.Clock
import com.faire.direct.FaireDirectRelationshipFetcher.BrandRelationshipInformationForBrand
import com.faire.direct.FaireDirectRelationshipFetcher.Companion.FAIRE_DIRECT_RELATIONSHIP_PENDING_ON_FIRST_ORDER_NOT_SOURCES
import com.faire.layout.persistence.BrandCustomerQueries
import com.faire.layout.persistence.BrandRelationshipQueries
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandCustomer
import com.faire.proto.data.BrandRelationship
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

// data loader for the core FD relationship fetcher
@Singleton
internal class LayoutFaireDirectRelationshipFetcherDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val wireCache: WireCache,
) : FaireDirectRelationshipFetcher.DataLoader {
    override fun fetchBrandRelationshipsForRetailer(
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, List<FaireDirectRelationshipFetcher.BrandRelationshipInformation>> {
        val now = clock.currentDateTime()
        return retailerTokens.associateWith { retailerToken ->
            transactor.callPrimaryReadOnly { session ->
                BrandRelationshipQueries.findFaireDirectRelationships(
                    session = session,
                    retailerToken = retailerToken,
                    now = now,
                )
            }
        }
    }

    override fun fetchBrandRelationshipsForBrand(
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, List<BrandRelationshipInformationForBrand>> {
        TODO("Not yet implemented")
    }

    override fun fetchRetailerEmail(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): EmailAddress? {
        return wireCache.getRetailer(retailerToken)?.emailAddress?.let { EmailAddress(it) }
    }

    override fun getBrandTokensWithNonFdLeadSourceByRetailerToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Set<Token<BRAND>> {
        return BrandCustomerQueries.findBrandTokensByRetailerTokenAndSources(
            session = session,
            retailerToken = retailerToken,
            sources = BrandCustomer.Source.getNonFdLeadSources(),
        )
    }

    override fun getImplicitBrandRelationshipsWithEmailDomain(
        emailDomain: String,
        brandTokens: Set<Token<BRAND>>,
        notSources: List<BrandCustomer.Source>,
        expirationDate: DateTime,
    ): Set<Token<BRAND>> {
        // TODO(kelvin.chu: implement when email domain is synced)
        return setOf()
    }

    override fun getImplicitBrandRelationshipsByEmailAddress(
        session: ReadSession,
        emailAddress: String,
        expirationDate: DateTime,
    ): Set<Token<BRAND>> {
        return BrandCustomerQueries.findBrandTokensByEmailAddressAndExcludedSources(
            session = session,
            retailerEmail = emailAddress,
            excludedSources = FAIRE_DIRECT_RELATIONSHIP_PENDING_ON_FIRST_ORDER_NOT_SOURCES,
        )
    }

    override fun getImplicitBrandRelationshipsByRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        expirationDate: DateTime,
    ): Set<Token<BRAND>> {
        return BrandCustomerQueries.findBrandTokensByRetailerTokenAndExcludedSources(
            session = session,
            retailerToken = retailerToken,
            excludedSources = FAIRE_DIRECT_RELATIONSHIP_PENDING_ON_FIRST_ORDER_NOT_SOURCES,
        )
    }

    override fun fetchConfirmedBrandRelationshipsForRetailerAndBrands(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        return transactor.callPrimaryReadOnly { session ->
            BrandRelationshipQueries.findConfirmedElevateRelationships(
                session = session,
                retailerToken = retailerToken,
                brandTokens = brandTokens,
            )
        }
    }

    override fun getImplicitBrandRelationshipsByEmailDomain(
        session: ReadSession,
        emailDomain: String,
        expirationDate: DateTime,
    ): Set<Token<BRAND>> {
        return setOf()
    }

    // the functions below do not apply to layout
    override fun doesRetailerHaveFaireDirectBrandRelationship(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>?,
        reasons: List<BrandRelationship.Reason>,
    ): Boolean {
        TODO("Not yet implemented")
    }

    @Deprecated("to be removed")
    override fun doesRetailerHaveFaireDirectReferralBrandRelationshipWithBrand(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        confirmationReasons: List<BrandRelationship.ConfirmationReason>,
    ): Boolean {
        TODO("Not yet implemented")
    }

    override fun getImplicitBrandRelationshipsWithEmailAndRetailerToken(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
        emailAddress: String,
        notSources: List<BrandCustomer.Source>,
        expirationDate: DateTime,
    ): Set<Token<BRAND>> {
        TODO("Not yet implemented")
    }
}
