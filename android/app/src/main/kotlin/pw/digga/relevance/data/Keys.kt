package pw.digga.relevance.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.bouncycastle.asn1.ASN1Encoding
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.crypto.engines.Salsa20Engine
import org.bouncycastle.crypto.engines.XSalsa20Engine
import org.bouncycastle.crypto.macs.Poly1305
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.ParametersWithIV
import org.bouncycastle.math.ec.rfc7748.X25519
import org.bouncycastle.util.Pack

// The store's signing key. It is made on the phone and leaves it only sealed for GitHub, like on the website (keystore.ts, sealed.ts).

/** A key in a PKCS#12 file, the way the build reads it */
class SigningKey(val file: ByteArray, val password: String, val alias: String, val certificate: X509Certificate, val own: Boolean) {
    val fingerprint: String = MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02X".format(it) }
    val pem: String get() = "-----BEGIN CERTIFICATE-----\r\n" + Base64.getMimeEncoder(64, "\r\n".toByteArray()).encodeToString(certificate.encoded) + "\r\n-----END CERTIFICATE-----\r\n"

    /** The key and what is needed to use it, as a ZIP file */
    fun backup(): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("relevance-signing-key.p12"))
            z.write(file)
            z.putNextEntry(ZipEntry("relevance-signing-key.txt"))
            z.write("Relevance signing key\n\nKeystore: relevance-signing-key.p12 (PKCS#12)\nAlias: $alias\nPassword: $password\nSHA-256: $fingerprint\n\nKeep this safe. Anyone with this file and password can sign apps as you.\n".toByteArray())
        }
    }.toByteArray()

    companion object {
        /** A copy saved by [backup], which holds its own password. Nothing for any other file. */
        fun restore(zip: ByteArray): SigningKey? {
            var file: ByteArray? = null
            var note = ""
            runCatching {
                java.util.zip.ZipInputStream(zip.inputStream()).use { z ->
                    generateSequence { z.nextEntry }.forEach { if (it.name.endsWith(".p12")) file = z.readBytes() else if (it.name.endsWith(".txt")) note = z.readBytes().decodeToString() }
                }
            }
            return read(file ?: return null, Regex("(?m)^Password: (.+)$").find(note)?.groupValues?.get(1)?.trim() ?: return null)
        }

        /** RSA 4096, valid for 35 years. Takes a phone a few seconds. */
        fun make(owner: String): SigningKey {
            val random = SecureRandom()
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(4096, random) }.generateKeyPair()
            val how = AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption, DERNull.INSTANCE)
            val name = X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.CN, "$owner via Relevance").addRDN(BCStyle.O, "Relevance").build()
            val day = 86_400_000L
            val from = System.currentTimeMillis() - day
            val content = V3TBSCertificateGenerator().apply {
                setSerialNumber(ASN1Integer(BigInteger(79, random).setBit(78)))
                setSignature(how)
                setIssuer(name)
                setSubject(name)
                setStartDate(Time(Date(from)))
                setEndDate(Time(Date(from + (35 * 365.25).toLong() * day)))
                setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(pair.public.encoded))
            }.generateTBSCertificate()
            val signature = Signature.getInstance("SHA256withRSA").run { initSign(pair.private); update(content.getEncoded(ASN1Encoding.DER)); sign() }
            val der = DERSequence(arrayOf(content, how, DERBitString(signature))).getEncoded(ASN1Encoding.DER)
            val certificate = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
            val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
            val password = String(CharArray(28) { chars[random.nextInt(chars.length)] })
            return SigningKey(pack(pair.private, certificate, "relevance", password), password, "relevance", certificate, false)
        }

        private fun pack(key: PrivateKey, certificate: X509Certificate, alias: String, password: String): ByteArray {
            val store = KeyStore.getInstance("PKCS12").apply { load(null, null) }
            store.setKeyEntry(alias, key, password.toCharArray(), arrayOf(certificate))
            return ByteArrayOutputStream().also { store.store(it, password.toCharArray()) }.toByteArray()
        }

        /** Checks a file of the user's own. */
        fun read(file: ByteArray, password: String): SigningKey {
            val store = KeyStore.getInstance("PKCS12")
            try {
                store.load(ByteArrayInputStream(file), password.toCharArray())
            } catch (e: Exception) {
                throw Problem("The file can't be opened. Is it a PKCS#12 file (.p12 or .pfx), and is the password right?")
            }
            val alias = store.aliases().toList().firstOrNull { store.isKeyEntry(it) } ?: throw Problem("There is no private key in this file.")
            val certificate = store.getCertificate(alias) as? X509Certificate ?: throw Problem("There is no certificate in this file.")
            return SigningKey(file, password, alias, certificate, true)
        }
    }
}

/** libsodium's crypto_box_seal: only the owner of the public key can open it. */
fun seal(message: ByteArray, to: ByteArray): ByteArray {
    val random = SecureRandom()
    val secret = ByteArray(32).also { X25519.generatePrivateKey(random, it) }
    val public = ByteArray(32).also { X25519.generatePublicKey(secret, 0, it, 0) }
    val nonce = ByteArray(24).also { n -> Blake2bDigest(192).run { update(public, 0, 32); update(to, 0, 32); doFinal(n, 0) } }
    val shared = ByteArray(32)
    if (!X25519.calculateAgreement(secret, 0, to, 0, shared, 0)) throw Problem("GitHub's key for secrets is not valid.")
    val stream = XSalsa20Engine().apply { init(true, ParametersWithIV(KeyParameter(hsalsa(shared)), nonce)) }
    // the first 32 bytes of the stream are the key of the check sum
    val once = ByteArray(32).also { stream.processBytes(it, 0, 32, it, 0) }
    val box = ByteArray(message.size).also { stream.processBytes(message, 0, message.size, it, 0) }
    val sum = ByteArray(16).also { t -> Poly1305().run { init(KeyParameter(once)); update(box, 0, box.size); doFinal(t, 0) } }
    return public + sum + box
}

private fun hsalsa(key: ByteArray): ByteArray {
    val s = IntArray(16)
    val sigma = intArrayOf(0x61707865, 0x3320646e, 0x79622d32, 0x6b206574)
    for (i in 0..3) { s[i * 5] = sigma[i]; s[1 + i] = Pack.littleEndianToInt(key, i * 4); s[11 + i] = Pack.littleEndianToInt(key, 16 + i * 4) }
    val x = IntArray(16)
    Salsa20Engine.salsaCore(20, s, x)
    val out = ByteArray(32)
    intArrayOf(0, 5, 10, 15, 6, 7, 8, 9).forEachIndexed { n, i -> Pack.intToLittleEndian(x[i] - s[i], out, n * 4) }
    return out
}
