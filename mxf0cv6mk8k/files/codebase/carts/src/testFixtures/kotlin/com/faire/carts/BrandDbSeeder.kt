package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toFaireCurrencyUnit
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.settings.AudienceCriteria.UserType
import com.faire.proto.settings.AudienceProfile
import com.faire.settings.audience.AudienceProfileDynamoDbTableWrapper
import com.faire.settings.audience.toMaterialized
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
class BrandDbSeeder @Inject internal constructor(
    private val audienceProfileDynamoDbTableWrapper: AudienceProfileDynamoDbTableWrapper,
) {
    fun seedShopCurrency(brandToken: Token<BRAND>, currency: CurrencyUnit, country: ISO3166Alpha3) {
        val profile = AudienceProfile(
            geoConstraint = GeoConstraint(country = country),
            isApparelRetailer = false,
            isEmployeeUser = false,
            userType = UserType.BRAND,
            brandInfo = AudienceProfile.BrandInfo(isApparel = false),
            currency = currency.toFaireCurrencyUnit(),
        )
        audienceProfileDynamoDbTableWrapper.upsert(
            mapOf(brandToken.id to profile.toMaterialized()),
            BrandDbSeeder::class.simpleName!!,
        )
    }
}
