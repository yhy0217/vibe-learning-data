package com.faire.direct

import com.faire.brand.crm.extensions.getNonFdLeadSources
import com.faire.carts.persistence.BrandRelationshipQueries
import com.faire.carts.persistence.DbBrandCustomerTable
import com.faire.carts.persistence.DbBrandRelationshipTable
import com.faire.carts.persistence.DbRetailerTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.applyIfNotNull
import com.faire.core.email.EmailAddress
import com.faire.core.time.Clock
import com.faire.direct.FaireDirectRelationshipFetcher.BrandRelationshipInformationForBrand
import com.faire.direct.FaireDirectRelationshipFetcher.Companion.FAIRE_DIRECT_BRAND_RELATIONSHIP_REASONS
import com.faire.direct.FaireDirectRelationshipFetcher.Companion.FAIRE_DIRECT_RELATIONSHIP_CONFIRMATION_REASONS
import com.faire.direct.FaireDirectRelationshipFetcher.Companion.FAIRE_DIRECT_RELATIONSHIP_PENDING_ON_FIRST_ORDER_NOT_SOURCES
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandCustomer
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.BrandRelationship.Reason.BRAND_ATTESTED_EXISTING_CUSTOMER
import com.faire.proto.data.BrandRelationship.Reason.PRE_EXISTING
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CartsFaireDirectRelationshipFetcherDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) : FaireDirectRelationshipFetcher.DataLoader {
    override fun fetchBrandRelationshipsForRetailer(
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, List<FaireDirectRelationshipFetcher.BrandRelationshipInformation>> {
        val now = clock.currentDateTime()
        return transactor.callReplicaReadOnly { session ->
            retailerTokens.associateWith { retailerToken ->
                BrandRelationshipQueries.getBrandTokensWithConfirmedOrUnexpiredRelationships(
                    session = session,
                    retailerToken = retailerToken,
                    now = now,
                ).map { brandRelationship ->
                    FaireDirectRelationshipFetcher.BrandRelationshipInformation(
                        brandToken = brandRelationship.brandToken,
                        isConfirmed = brandRelationship.confirmedAt != null,
                    )
                }
            }
        }
    }

    override fun fetchBrandRelationshipsForBrand(
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, List<BrandRelationshipInformationForBrand>> {
        TODO("Not yet implemented")
    }

    override fun fetchConfirmedBrandRelationshipsForRetailerAndBrands(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandRelationshipTable) { relationship ->
                addEq(relationship.cid.retailerToken, retailerToken)
                addIsNotNull(relationship.confirmedAt)
                addIn(relationship.confirmationReason, FAIRE_DIRECT_RELATIONSHIP_CONFIRMATION_REASONS)
                addIn(relationship.reason, FAIRE_DIRECT_BRAND_RELATIONSHIP_REASONS - setOf(PRE_EXISTING, BRAND_ATTESTED_EXISTING_CUSTOMER))
                addEq(relationship.deleted, false)
                addIn(relationship.brandToken, brandTokens)
                project(relationship.brandToken)
            }.set()
        }
    }

    override fun doesRetailerHaveFaireDirectBrandRelationship(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>?,
        reasons: List<BrandRelationship.Reason>,
    ): Boolean {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbBrandRelationshipTable) { relationship ->
                addEq(relationship.cid.retailerToken, retailerToken)
                addIsNotNull(relationship.confirmedAt)
                addIn(relationship.reason, reasons)
                addEq(relationship.deleted, false)
                applyIfNotNull(brandToken) {
                    addEq(relationship.brandToken, it)
                }
            }.exists()
        }
    }

    override fun doesRetailerHaveFaireDirectReferralBrandRelationshipWithBrand(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        confirmationReasons: List<BrandRelationship.ConfirmationReason>,
    ): Boolean {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbBrandRelationshipTable) { relationship ->
                addEq(relationship.cid.retailerToken, retailerToken)
                addIsNotNull(relationship.confirmedAt)
                addIn(relationship.confirmationReason, confirmationReasons.ifEmpty { FAIRE_DIRECT_RELATIONSHIP_CONFIRMATION_REASONS })
                addIn(relationship.reason, FAIRE_DIRECT_BRAND_RELATIONSHIP_REASONS - setOf(PRE_EXISTING, BRAND_ATTESTED_EXISTING_CUSTOMER))
                addEq(relationship.deleted, false)
                addEq(relationship.brandToken, brandToken)
            }.exists()
        }
    }

    override fun getBrandTokensWithNonFdLeadSourceByRetailerToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandCustomerTable) { customer ->
            addEq(customer.deleted, false)
            addEq(customer.retailerToken, retailerToken)
            addIn(customer.source, BrandCustomer.Source.getNonFdLeadSources())
            project(customer.brandToken)
        }.set()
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

    override fun getImplicitBrandRelationshipsWithEmailDomain(
        emailDomain: String,
        brandTokens: Set<Token<BRAND>>,
        notSources: List<BrandCustomer.Source>,
        expirationDate: DateTime,
    ): Set<Token<BRAND>> {
        TODO("Not yet implemented")
    }

    override fun fetchRetailerEmail(session: ReadSession, retailerToken: Token<RETAILER>): EmailAddress? {
        return session.createYawnProjectedCriteria(DbRetailerTable) { retailer ->
            val ownerUser = join(retailer.ownerUser)
            addEq(retailer.token, retailerToken)
            project(ownerUser.emailAddress)
        }.uniqueResult()
    }

    override fun getImplicitBrandRelationshipsByEmailAddress(
        session: ReadSession,
        emailAddress: String,
        expirationDate: DateTime,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandCustomerTable) { customer ->
            addEq(customer.deleted, false)
            addEq(customer.emailAddress, emailAddress)
            addNotIn(customer.source, FAIRE_DIRECT_RELATIONSHIP_PENDING_ON_FIRST_ORDER_NOT_SOURCES)
            project(customer.brandToken)
        }.set()
    }

    override fun getImplicitBrandRelationshipsByEmailDomain(
        session: ReadSession,
        emailDomain: String,
        expirationDate: DateTime,
    ): Set<Token<BRAND>> {
        // TODO(kelvin.chu: sync email domain to carts)
        return setOf()
    }

    override fun getImplicitBrandRelationshipsByRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        expirationDate: DateTime,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandCustomerTable) { customer ->
            addEq(customer.deleted, false)
            addEq(customer.retailerToken, retailerToken)
            addNotIn(customer.source, FAIRE_DIRECT_RELATIONSHIP_PENDING_ON_FIRST_ORDER_NOT_SOURCES)
            project(customer.brandToken)
        }.set()
    }
}
