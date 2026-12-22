package com.faire.catalogs.products.tax.classification

import com.faire.common.test.ResettableFake
import com.faire.vendor.amtcc.AmtccDownloadResult
import com.faire.vendor.amtcc.AmtccSftpService
import com.faire.vendor.amtcc.AmtccUploadResult
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * In-memory [AmtccSftpService] for tests. Acts like a tiny filesystem keyed by filename:
 * [stage] seeds the outbound folder, the service mirrors what the real
 * implementation would return (`Success` with the seeded content, `Failure` for
 * unknown filenames). [setListResult] lets a test simulate an outbound list.
 *
 * Bound as the [AmtccSftpService] in the catalogs test app module; tests can
 * inject it directly to seed state and inspect uploads.
 */
@Singleton
class FakeAmtccSftpService @Inject constructor() : AmtccSftpService, ResettableFake {
    private val outbound = mutableMapOf<String, String>()
    private val inbound = mutableMapOf<String, String>()
    private var listOverride: List<String>? = null

    /** Seed a result file in the outbound folder for download tests. */
    fun stage(filename: String, content: String) {
        outbound[filename] = content
    }

    /** Override what [listCompletedClassificationFiles] returns; useful for "no new files". */
    fun setListResult(filenames: List<String>) {
        listOverride = filenames
    }

    /** Returns what was uploaded via [uploadClassificationFile], keyed by filename. */
    fun uploads(): Map<String, String> = inbound.toMap()

    override fun reset() {
        outbound.clear()
        inbound.clear()
        listOverride = null
    }

    override fun listCompletedClassificationFiles(): List<String> {
        return listOverride ?: outbound.keys.toList()
    }

    override fun downloadClassificationFile(filename: String): AmtccDownloadResult {
        val content = outbound[filename]
            ?: return AmtccDownloadResult.Failure("File not found: $filename")
        return AmtccDownloadResult.Success(filename = filename, content = content)
    }

    override fun uploadClassificationFile(filename: String, content: String): AmtccUploadResult {
        inbound[filename] = content
        return AmtccUploadResult.Success(remotePath = "/Faire/Faire_Inbound/$filename")
    }
}
