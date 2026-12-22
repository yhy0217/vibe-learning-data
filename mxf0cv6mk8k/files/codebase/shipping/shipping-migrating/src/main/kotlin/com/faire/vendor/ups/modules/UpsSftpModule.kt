package com.faire.vendor.ups.modules

import com.faire.common.sftp.RealSftpClient
import com.faire.common.sftp.SftpClient
import com.faire.common.sftp.SftpCredentials
import com.faire.core.misk.inject.KAbstractModule
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipments.ShippingSecretConfigKey.UPS_SFTP_PASSWORD
import com.faire.shipments.ShippingSecretConfigKey.UPS_SFTP_USERNAME
import com.google.inject.Provides
import jakarta.inject.Singleton

private const val UPS_SFTP_URL = "ftp2.ups.com"
private const val UPS_SFTP_PORT = 10022

object UpsSftpModule : KAbstractModule() {
    @Singleton
    @Provides
    @ForUpsCustomSolution
    internal fun providesSftpCustomSolutionClient(
        secretConfigVars: SecretConfigVars,
    ): SftpClient {
        return RealSftpClient(
            credentials = SftpCredentials(
                username = secretConfigVars.getSecret(UPS_SFTP_USERNAME)?.unsafelyDecode() ?: "",
                privateKeyFile = null,
                password = secretConfigVars.getSecret(UPS_SFTP_PASSWORD)?.unsafelyDecode(),
                host = UPS_SFTP_URL,
                port = UPS_SFTP_PORT,
            ),
        )
    }
}
