package com.fitfolio.core.weather

import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Stack
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Pure-JDK localhost X.509 certificate generator for real-TLS `MockWebServer` unit tests.
 */
internal object TestTlsSupport {

    data class TlsBundle(
        val serverSocketFactory: SSLSocketFactory,
        val clientOkHttp: OkHttpClient,
    )

    fun createLocalhostTls(): TlsBundle {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val kp = kpg.generateKeyPair()
        val certBytes = buildSelfSignedLocalhostCert(kp)
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate

        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("localhost", kp.private, CharArray(0), arrayOf<Certificate>(cert))
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(ks, CharArray(0))
        }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(ks)
        }
        val trustManager = tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, arrayOf(trustManager), null)
        }
        val client = OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .build()
        return TlsBundle(
            serverSocketFactory = sslContext.socketFactory,
            clientOkHttp = client,
        )
    }

    private fun buildSelfSignedLocalhostCert(kp: KeyPair): ByteArray {
        val version = derTag(0xA0, derInt(BigInteger.valueOf(2)))
        val serial = derInt(BigInteger.valueOf(System.currentTimeMillis()))
        val sigAlg = derSeq(derOid(intArrayOf(1, 2, 840, 113549, 1, 1, 11)), byteArrayOf(0x05, 0x00))
        val name = derSeq(derSet(derSeq(derOid(intArrayOf(2, 5, 4, 3)), derUtf8("localhost"))))
        val validity = derSeq(derUtcTime("200101000000Z"), derUtcTime("400101000000Z"))
        val spki = kp.public.encoded
        val san = derSeq(
            derTag(0x82, "localhost".toByteArray(Charsets.US_ASCII)),
            derTag(0x87, byteArrayOf(127, 0, 0, 1)),
        )
        val sanExt = derSeq(derOid(intArrayOf(2, 5, 29, 17)), derOctetString(san))
        val exts = derTag(0xA3, derSeq(sanExt))
        val tbs = derSeq(version, serial, sigAlg, name, validity, name, spki, exts)

        val sig = Signature.getInstance("SHA256withRSA").apply {
            initSign(kp.private)
            update(tbs)
        }.sign()
        val bitString = ByteArray(sig.size + 1)
        System.arraycopy(sig, 0, bitString, 1, sig.size)
        return derSeq(tbs, sigAlg, derTag(0x03, bitString))
    }

    private fun derInt(v: BigInteger): ByteArray = derTag(0x02, v.toByteArray())
    private fun derOctetString(b: ByteArray): ByteArray = derTag(0x04, b)
    private fun derUtf8(s: String): ByteArray = derTag(0x0C, s.toByteArray(Charsets.UTF_8))
    private fun derUtcTime(s: String): ByteArray = derTag(0x17, s.toByteArray(Charsets.US_ASCII))
    private fun derSeq(vararg items: ByteArray): ByteArray = derTag(0x30, concat(*items))
    private fun derSet(vararg items: ByteArray): ByteArray = derTag(0x31, concat(*items))

    private fun derOid(arcs: IntArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(arcs[0] * 40 + arcs[1])
        for (i in 2 until arcs.size) {
            var value = arcs[i]
            if (value < 128) {
                out.write(value)
            } else {
                val stack = Stack<Int>()
                stack.push(value and 0x7F)
                while ((value ushr 7).also { value = it } > 0) {
                    stack.push((value and 0x7F) or 0x80)
                }
                while (stack.isNotEmpty()) out.write(stack.pop())
            }
        }
        return derTag(0x06, out.toByteArray())
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        if (len < 128) {
            out.write(len)
        } else {
            val lenBytes = BigInteger.valueOf(len.toLong()).toByteArray()
            val start = if (lenBytes[0].toInt() == 0) 1 else 0
            val count = lenBytes.size - start
            out.write(0x80 or count)
            out.write(lenBytes, start, count)
        }
        out.write(content, 0, content.size)
        return out.toByteArray()
    }

    private fun concat(vararg items: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (item in items) out.write(item, 0, item.size)
        return out.toByteArray()
    }
}
