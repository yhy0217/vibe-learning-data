package com.faire.misk.logging

import com.faire.localization.StringsBundleProvider

/**
 * Registers a tiny strings bundle scoped to misk-core's integrationTest, backed by
 * `src/integrationTest/resources/misk_core_integration_test_strings/strings_<locale>.properties`.
 *
 * Hosts test fixture keys (e.g. for constructing a [com.faire.service.LocalizedMessage] in
 * `RequestLoggingInterceptorTest`) so we don't have to depend on a production string key whose
 * bundle lives in a downstream module that's not on misk-core's test classpath.
 */
class MiskCoreIntegrationTestStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "misk_core_integration_test_strings/strings"
}
