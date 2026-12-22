package com.faire.vendor.ups

import com.faire.core.env.Env

/**
 * Whether this environment is allowed to open a connection to UPS's SFTP host.
 *
 * UPS provides no test SFTP environment, and `UpsSftpModule` points every environment at the real
 * `ftp2.ups.com`, so this allowlist is the only thing keeping non-production pods off it. Beyond
 * uploading invalid tracking codes, non-production logins fail against the shared account and UPS
 * disconnects the source with "too many bad authentication attempts" — which production shares.
 *
 * Deliberately not [Env.isProduction], which is also true in TOOLS / TOOLS2. [Env.isTest] keeps the
 * integration tests' FakeSftpClient path live.
 */
val Env.canConnectToUpsSftp: Boolean
    get() = name == Env.PRODUCTION || isTest
