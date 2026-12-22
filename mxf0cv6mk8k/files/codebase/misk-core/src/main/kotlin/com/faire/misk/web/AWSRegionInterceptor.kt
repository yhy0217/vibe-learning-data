package com.faire.misk.web

import com.faire.core.env.AwsRegion
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor

/** Adds a response header with the AWS region of the service. */
internal class AWSRegionInterceptor private constructor(
    private val awsRegionProvider: Provider<AwsRegion>,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        chain.httpCall.setResponseHeader(X_FAIRE_REGION_HEADER, awsRegionProvider.get().region)
        return chain.proceed(chain.httpCall)
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val awsRegionProvider: Provider<AwsRegion>,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor =
            AWSRegionInterceptor(awsRegionProvider)
    }

    companion object {
        const val X_FAIRE_REGION_HEADER = "X-FAIRE-REGION"
    }
}
