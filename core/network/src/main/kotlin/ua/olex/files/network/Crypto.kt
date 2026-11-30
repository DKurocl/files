package ua.olex.files.network

import java.security.Security
import org.bouncycastle.jce.provider.BouncyCastleProvider

internal object Crypto {
    /** Android ships a cut-down BouncyCastle under the name "BC"; the SSH and SMB libraries need the full one. */
    fun useBouncyCastle() {
        if (Security.getProvider("BC")?.javaClass?.name == BouncyCastleProvider::class.java.name) return
        Security.removeProvider("BC")
        Security.insertProviderAt(BouncyCastleProvider(), 1)
    }
}
