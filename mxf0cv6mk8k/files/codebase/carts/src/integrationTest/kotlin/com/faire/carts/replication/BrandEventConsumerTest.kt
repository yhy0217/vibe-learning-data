package com.faire.carts.replication

import com.faire.address.Country.CAN
import com.faire.address.Country.IND
import com.faire.address.Country.ITA
import com.faire.address.Country.USA
import com.faire.address.GeoConstraints
import com.faire.address.LegacyStateOrProvince
import com.faire.address.LegacyStateOrProvince.BC
import com.faire.address.RetailerRegions.EU_RETAILER_REGION
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.BrandQueries
import com.faire.carts.persistence.DbAddressTable
import com.faire.carts.persistence.DbBrandTable
import com.faire.carts.persistence.DbImageTable
import com.faire.carts.persistence.DbUserTable
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Address
import com.faire.proto.data.Address.UspsType.COMMERCIAL
import com.faire.proto.data.Address.UspsType.MIXED
import com.faire.proto.data.Brand
import com.faire.proto.data.CountryGroup.EUROPEAN_UNION
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.DEFAULT_BRAND
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.StateOrProvince.ITA_MN
import com.faire.proto.data.StateOrProvince.USA_CA
import com.faire.proto.idv.BusinessIdentifier
import com.faire.proto.idv.BusinessIdentifier.IdentifierState.VALID
import com.faire.proto.idv.BusinessIdentifier.IdentifierType.AUSTRALIA_GST
import com.faire.proto.idv.BusinessIdentifier.IdentifierType.VAT
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    @RunJobs
    fun `upserting brands`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(
            token = brandToken,
            vacationStartAt = clock.currentDateTime().plusDays(7),
            vacationEndAt = clock.currentDateTime().plusDays(14),
            leadTimeDays = 3L,
            upperBoundLeadTimeDays = 10L,
            lowerBoundLeadTimeDays = 2L,
            forbidsOnlineOnlyRetailers = true,
            forbidsSocialMediaOnlyRetailers = false,
            forbidsBusinessUseBuyers = false,
            restrictedGeoConstraints = listOf(GeoConstraints.EUROPE_GEOCONSTRAINT, GeoConstraints.USA_GEOCONSTRAINT),
            forbiddenStates = listOf("FL"),
            madeInCountry = USA,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            with(dbBrand) {
                assertThat(name).isEqualTo("Brand 1")
                assertThat(firstOrderMinimumAmountCents).isEqualTo(100_00L)
                assertThat(reorderMinimumAmountCents).isEqualTo(50_00L)
                assertThat(vacationStartDate).isEqualTo(clock.currentDateTime().plusDays(7))
                assertThat(vacationEndDate).isEqualTo(clock.currentDateTime().plusDays(14))
                assertThat(leadTimeDays).isEqualTo(3L)
                assertThat(upperBoundLeadTimeDays).isEqualTo(10L)
                assertThat(lowerBoundLeadTimeDays).isEqualTo(2L)
                assertThat(forbidsOnlineOnlyRetailers).isTrue()
                assertThat(forbidsSocialMediaOnlyRetailers).isFalse()
                assertThat(forbidsBusinessUseBuyers).isFalse()
                assertThat(restrictedGeos.map { Pair(it.geoConstraint, it.state) }).containsExactlyInAnyOrder(
                    Pair(GeoConstraints.EUROPE_GEOCONSTRAINT, null),
                    Pair(GeoConstraints.USA_GEOCONSTRAINT, null),
                    Pair(null, LegacyStateOrProvince.FL),
                )
                assertThat(allowsScheduledOrders).isTrue()
                assertThat(defaultShippingCountry).isNull()
                assertThat(defaultShippingState).isNull()
                assertThat(basedIn).isNull()
                assertThat(basedInState).isNull()
                assertThat(shipsFrom).isNull()
                assertThat(inferredShipsFrom).isNull()
                assertThat(profileImage).isNull()
                assertThat(shopCurrency).isEqualTo(USD)
                assertThat(isCurrentlyTopShop).isFalse()
                assertThat(madeIn).isEqualTo(USA)
                assertThat(fulfilledByFaireStatus).isEqualTo(FulfilledByFaireStatusType.NOT_ENROLLED)

                val minimum = minimums.single()
                assertThat(minimum.currency).isEqualTo(USD)
                assertThat(minimum.country).isEqualTo(USA)
                assertThat(minimum.firstOrderMinimumAmountCents).isEqualTo(100_00L)
                assertThat(minimum.reorderMinimumAmountCents).isEqualTo(50_00L)
            }
        }

        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(
                name = "TreatPod",
                lowerBoundLeadTimeDays = 1L,
                minimums = event.minimums!! + listOf(
                    Brand.Minimum(
                        retailerRegion = EU_RETAILER_REGION,
                        firstOrderMinimum = moneyOf(80_00L, EUR),
                        reorderMinimum = moneyOf(40_00L, EUR),
                    ),
                ),
                forbidsSocialMediaOnlyRetailers = true,
                forbidsBusinessUseBuyers = true,
                forbiddenStates = listOf("CA", "OR", "WA"),
                allowsScheduledOrders = true,
                defaultShippingCountry = ITA,
                defaultShippingState = ITA_MN,
                basedInCountry = CAN,
                basedInState = BC,
                shipsFromCountry = IND,
                inferredShipsFromCountry = CAN,
                isCurrentlyTopShop = true,
                madeInCountry = CAN,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            with(dbBrand) {
                assertThat(name).isEqualTo("TreatPod")
                assertThat(firstOrderMinimumAmountCents).isEqualTo(100_00L)
                assertThat(reorderMinimumAmountCents).isEqualTo(50_00L)
                assertThat(vacationStartDate).isEqualTo(clock.currentDateTime().plusDays(7))
                assertThat(vacationEndDate).isEqualTo(clock.currentDateTime().plusDays(14))
                assertThat(leadTimeDays).isEqualTo(3L)
                assertThat(upperBoundLeadTimeDays).isEqualTo(10L)
                assertThat(lowerBoundLeadTimeDays).isEqualTo(1)
                assertThat(forbidsOnlineOnlyRetailers).isTrue()
                assertThat(forbidsSocialMediaOnlyRetailers).isTrue()
                assertThat(forbidsBusinessUseBuyers).isTrue()
                assertThat(restrictedGeos.map { Pair(it.geoConstraint, it.state) }).containsExactlyInAnyOrder(
                    Pair(GeoConstraints.EUROPE_GEOCONSTRAINT, null),
                    Pair(GeoConstraints.USA_GEOCONSTRAINT, null),
                    Pair(null, LegacyStateOrProvince.CA),
                    Pair(null, LegacyStateOrProvince.WA),
                    Pair(null, LegacyStateOrProvince.OR),
                )
                assertThat(allowsScheduledOrders).isTrue()
                assertThat(defaultShippingCountry).isEqualTo(ITA)
                assertThat(defaultShippingState).isEqualTo(ITA_MN)
                assertThat(basedIn).isEqualTo(CAN)
                assertThat(basedInState).isEqualTo(BC)
                assertThat(shipsFrom).isEqualTo(IND)
                assertThat(inferredShipsFrom).isEqualTo(CAN)
                assertThat(madeIn).isEqualTo(CAN)
                assertThat(profileImage).isNull()
                assertThat(shopCurrency).isEqualTo(USD)
                assertThat(isCurrentlyTopShop).isTrue()

                assertThat(minimums).hasSize(2)

                val usMinimum = minimums.single { it.currency == USD }
                assertThat(usMinimum.country).isEqualTo(USA)
                assertThat(usMinimum.firstOrderMinimumAmountCents).isEqualTo(100_00L)
                assertThat(usMinimum.reorderMinimumAmountCents).isEqualTo(50_00L)

                val euMinimum = minimums.single { it.currency == EUR }
                assertThat(euMinimum.countryGroup).isEqualTo(EUROPEAN_UNION)
                assertThat(euMinimum.firstOrderMinimumAmountCents).isEqualTo(80_00L)
                assertThat(euMinimum.reorderMinimumAmountCents).isEqualTo(40_00L)
            }
        }
    }

    @Test
    fun `updating profile image`() {
        val brandToken = Token.generate<BRAND>()
        val profileImageToken = Token.generate<IMAGE>()
        testSetupHelper.createBrand(
            token = brandToken,
            profileImage = Image(
                token = profileImageToken.id,
                url = "https://cdn.faire.com/brands/profile-images/$brandToken",
                type = DEFAULT_BRAND,
                tags = listOf("tag1", "tag2", "tag3"),
                width = 200L,
                height = 200L,
                sequence = 1L,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            with(dbBrand.profileImage!!) {
                assertThat(token).isEqualTo(profileImageToken)
                assertThat(type).isEqualTo(DEFAULT_BRAND)
                assertThat(tags).containsExactlyInAnyOrder("tag1", "tag2", "tag3")
                assertThat(url).isEqualTo("https://cdn.faire.com/brands/profile-images/$brandToken")
                assertThat(width).isEqualTo(200L)
                assertThat(height).isEqualTo(200L)
                assertThat(sequence).isEqualTo(1)
            }
        }

        // Change fields on existing profile image
        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(
                profileImage = event.profileImage!!.copy(
                    type = HERO,
                    tags = listOf("tag4", "tag5"),
                    width = 300L,
                    height = 300L,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            with(dbBrand.profileImage!!) {
                assertThat(token).isEqualTo(profileImageToken)
                assertThat(type).isEqualTo(HERO)
                assertThat(tags).containsExactlyInAnyOrder("tag4", "tag5")
                assertThat(url).isEqualTo("https://cdn.faire.com/brands/profile-images/$brandToken")
                assertThat(width).isEqualTo(300L)
                assertThat(height).isEqualTo(300L)
                assertThat(sequence).isEqualTo(1)
            }
        }

        // Change profile image

        val newProfileImageToken = Token.generate<IMAGE>()
        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(
                profileImage = Image(
                    token = newProfileImageToken.id,
                    url = "https://cdn.faire.com/brands/profile-images/$brandToken-002",
                    type = DEFAULT_BRAND,
                    tags = listOf("tag4", "tag5"),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            with(dbBrand.profileImage!!) {
                assertThat(token).isEqualTo(newProfileImageToken)
                assertThat(type).isEqualTo(DEFAULT_BRAND)
                assertThat(tags).containsExactlyInAnyOrder("tag4", "tag5")
                assertThat(url).isEqualTo("https://cdn.faire.com/brands/profile-images/$brandToken-002")
            }

            // We don't delete images since they're shared across brands on staging,
            // and past attempts to delete have caused errors
            assertThat(
                session.createYawnCriteria(DbImageTable) { images ->
                    addEq(images.token, profileImageToken)
                }.exists(),
            ).isTrue()
        }

        // Remove profile image
        // This shouldn't be possible because profile images are required but make sure the code doesn't blow up
        testSetupHelper.updateBrand(brandToken) { event -> event.copy(profileImage = null) }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            assertThat(dbBrand.profileImage).isNull()
            // We don't delete images since they're shared across brands on staging,
            // and past attempts to delete have caused errors
            assertThat(
                session.createYawnCriteria(DbImageTable) { images ->
                    addEq(images.token, newProfileImageToken)
                }.exists(),
            ).isTrue()
        }
    }

    @Test
    fun `updating business identifiers`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(
            token = brandToken,
            businessIdentifiers = listOf(
                BusinessIdentifier(identifierType = VAT, identifierValue = "12345", state = VALID),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            with(dbBrand.businessIdentifiers.single()) {
                assertThat(cid.identifierType).isEqualTo(VAT)
                assertThat(identifierValue).isEqualTo("12345")
                assertThat(state).isEqualTo(VALID)
            }
        }

        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(
                businessIdentifiers = listOf(
                    BusinessIdentifier(identifierType = VAT, identifierValue = "1234567", state = VALID),
                    BusinessIdentifier(identifierType = AUSTRALIA_GST, identifierValue = "abcdefg", state = VALID),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            with(dbBrand.businessIdentifiers) {
                assertThat(this).hasSize(2)

                val vatIdentifier = single { it.cid.identifierType == VAT }
                assertThat(vatIdentifier.identifierValue).isEqualTo("1234567")
                assertThat(vatIdentifier.state).isEqualTo(VALID)

                val ausIdentifier = single { it.cid.identifierType == AUSTRALIA_GST }
                assertThat(ausIdentifier.identifierValue).isEqualTo("abcdefg")
                assertThat(ausIdentifier.state).isEqualTo(VALID)
            }
        }

        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(businessIdentifiers = listOf())
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            assertThat(dbBrand.businessIdentifiers).isEmpty()
        }
    }

    @Test
    fun `updating shipping address`() {
        val addressToken = Token.generate<ADDRESS>()
        val brandToken = Token.generate<BRAND>()
        val event = testSetupHelper.createBrand(
            token = brandToken,
            shipsFromAddress = Address(
                token = addressToken.id,
                address1 = "300 California St",
                city = "San Francisco",
                state = "California",
                stateOrProvince = USA_CA,
                postalCode = "94105",
                country = "USA",
                latitude = 37.793450,
                longitude = -122.400340,
                uspsType = COMMERCIAL,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            with(dbBrand.shippingAddress!!) {
                assertThat(token).isEqualTo(addressToken)
                assertThat(stateOrProvince).isEqualTo(USA_CA)
                assertThat(country).isEqualTo(USA)
                assertThat(postalCode).isEqualTo("94105")
                assertThat(latitude).isEqualTo(37.793450)
                assertThat(longitude).isEqualTo(-122.400340)
                assertThat(city).isEqualTo("San Francisco")
                assertThat(uspsType).isEqualTo(COMMERCIAL)
            }
        }

        val newAddressToken = Token.generate<ADDRESS>()
        val newAddress = event.shipsFromAddress!!.copy(
            token = newAddressToken.id,
            address1 = "115 Sansome St",
        )

        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(shipsFromAddress = newAddress)
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            with(dbBrand.shippingAddress!!) {
                assertThat(token).isEqualTo(newAddressToken)
                assertThat(stateOrProvince).isEqualTo(USA_CA)
                assertThat(country).isEqualTo(USA)
                assertThat(postalCode).isEqualTo("94105")
                assertThat(latitude).isEqualTo(37.793450)
                assertThat(longitude).isEqualTo(-122.400340)
                assertThat(city).isEqualTo("San Francisco")
                assertThat(uspsType).isEqualTo(COMMERCIAL)
            }

            assertThat(
                session.createYawnCriteria(DbAddressTable) { addresses ->
                    addEq(addresses.token, addressToken)
                }.exists(),
            ).isFalse()
        }

        // A BrandEvent carrying an inline snapshot of the address it is already linked to must not write it.
        // Those columns belong to the versioned AddressEvent stream; the snapshot is an unversioned copy that can
        // be older, so applying it could roll the row back with no later event to repair it.
        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(
                shipsFromAddress = newAddress.copy(
                    latitude = 37.791430,
                    longitude = -122.401040,
                    uspsType = MIXED,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()!!
            with(dbBrand.shippingAddress!!) {
                // Still linked to the same row, and the row still holds the values the address stream wrote.
                assertThat(token).isEqualTo(newAddressToken)
                assertThat(stateOrProvince).isEqualTo(USA_CA)
                assertThat(country).isEqualTo(USA)
                assertThat(postalCode).isEqualTo("94105")
                assertThat(latitude).isEqualTo(37.793450)
                assertThat(longitude).isEqualTo(-122.400340)
                assertThat(city).isEqualTo("San Francisco")
                assertThat(uspsType).isEqualTo(COMMERCIAL)
            }
        }
    }

    @Test
    fun `owner user is set if not set on brand`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken, ownerUserToken = null)

        transactor.callReplicaReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            assertThat(dbBrand.ownerUserToken).isNull()
        }

        val ownerUserToken = testSetupHelper.createUser().token

        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(ownerUserToken = ownerUserToken)
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            assertThat(dbBrand.ownerUserToken).isEqualTo(ownerUserToken)
        }
    }

    @Test
    fun `owner user is null if the new user is not yet replicated but the token is not null`() {
        val brandToken = Token.generate<BRAND>()
        val ownerUserToken = testSetupHelper.createUser().token
        testSetupHelper.createBrand(token = brandToken, ownerUserToken = ownerUserToken)

        transactor.callReplicaReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            assertThat(dbBrand.ownerUserToken).isEqualTo(ownerUserToken)
            val dbUser = session.createYawnCriteria(DbUserTable) { users ->
                addEq(users.token, ownerUserToken)
            }.uniqueResult()
            assertThat(dbUser).isNotNull()
        }

        val newOwnerUserToken = Token.generate<USER>()

        testSetupHelper.updateBrand(brandToken) { event ->
            event.copy(ownerUserToken = newOwnerUserToken)
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            assertThat(dbBrand.ownerUserToken).isEqualTo(newOwnerUserToken)

            val dbUser = session.createYawnCriteria(DbUserTable) { users ->
                addEq(users.token, newOwnerUserToken)
            }.uniqueResult()
            assertThat(dbUser).isNull()
        }
    }

    @Test
    fun `forbidsBusinessUseBuyers defaults to false when absent from BrandEvent`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(
            token = brandToken,
            forbidsBusinessUseBuyers = null,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            assertThat(dbBrand.forbidsBusinessUseBuyers).isFalse()
        }
    }

    @Test
    fun `fulfilled by faire status is correctly replicated`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(
            token = brandToken,
            active = false,
            shipsFromCountry = USA,
            basedInCountry = CAN,
            inferredShipsFromCountry = IND,
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITHOUT_BENEFITS_GLOBAL,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            with(dbBrand) {
                assertThat(name).isEqualTo("Brand 1")
                assertThat(token).isEqualTo(brandToken)
                assertThat(active).isFalse()
                assertThat(shipsFrom).isEqualTo(USA)
                assertThat(basedIn).isEqualTo(CAN)
                assertThat(inferredShipsFrom).isEqualTo(IND)
                assertThat(fulfilledByFaireStatus).isEqualTo(FulfilledByFaireStatusType.ENROLLED_WITHOUT_BENEFITS_GLOBAL)
            }
        }
    }
}
