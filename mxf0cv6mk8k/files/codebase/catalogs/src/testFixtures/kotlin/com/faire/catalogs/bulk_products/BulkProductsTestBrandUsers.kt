package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.brand.FakeInternalBrandStateServiceApi
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.localization.LocaleKey
import com.faire.proto.data.Brand
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BulkProductsTestBrandUsers @Inject internal constructor(
    private val brandBuilderProvider: Provider<BrandBuilder>,
    private val brandUserTesterFactory: BrandUserTester.Factory,
    private val internalBrandStateServiceApi: FakeInternalBrandStateServiceApi,
) {
    fun signUpActivatedBrandUser(
        localeKey: LocaleKey = LocaleKey.ENGLISH,
        configure: BrandBuilder.() -> BrandBuilder = { setBasedIn(Country.USA) },
    ): BrandUserTester {
        val brand = brandBuilderProvider.get().configure().build(catalogLocaleKey = localeKey)
        internalBrandStateServiceApi.setBrandState(brand.token, Brand.State.PROFILE_ACTIVATED)
        val brandUser = brandUserTesterFactory.signUp(brand, localeKey)
        brandUser.setLocale(localeKey)
        return brandUser
    }
}
