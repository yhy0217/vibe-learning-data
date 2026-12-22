package com.faire.catalogs.test.users

import com.faire.common.toToken
import com.faire.scenario.TestScenarioDataResetter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.Optional

@Singleton
internal class RetailerUserTesterScenarioDataResetter @Inject constructor(
    private val retailerUserTesterFactory: RetailerUserTester.Factory,
) : TestScenarioDataResetter<RetailerUserTester> {
    override fun getHandledType(): Class<RetailerUserTester> {
        return RetailerUserTester::class.java
    }

    override fun resetTestData(testData: RetailerUserTester): RetailerUserTester {
        return retailerUserTesterFactory.signUp(
            localeKey = testData.localeKey!!,
            userToken = Optional.of(testData.basicUser.token!!.toToken()),
            retailerToken = Optional.of(testData.retailerToken),
        )
    }
}
