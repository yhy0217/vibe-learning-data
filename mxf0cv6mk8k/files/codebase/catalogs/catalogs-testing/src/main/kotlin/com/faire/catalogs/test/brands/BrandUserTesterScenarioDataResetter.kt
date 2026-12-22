package com.faire.catalogs.test.brands

import com.faire.scenario.TestScenarioDataResetter
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandUserTesterScenarioDataResetter @Inject constructor(
    private val brandUserTesterFactory: BrandUserTester.Factory,
) : TestScenarioDataResetter<BrandUserTester> {
    override fun getHandledType(): Class<BrandUserTester> {
        return BrandUserTester::class.java
    }

    override fun resetTestData(testData: BrandUserTester): BrandUserTester {
        return brandUserTesterFactory.signUp(testData.brand, testData.localeKey!!)
    }
}
