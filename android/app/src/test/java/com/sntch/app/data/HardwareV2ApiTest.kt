package com.sntch.app.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Locale

class HardwareV2ApiTest {
    private fun certificate(name: String = "controller-v2/controller.pem"): String = javaClass.classLoader!!
        .getResourceAsStream(name)!!.bufferedReader().use { it.readText() }

    private fun trustJson(
        certificatePem: String = certificate("controller-v2/controller-uri-san.pem"),
        hardwareId: String = "sntch-554433221100",
        fingerprint: String = certificateSha256(certificatePem),
    ) =
        JSONObject()
            .put("version", 1)
            .put("hardwareId", hardwareId)
            .put("address", "192.168.4.1")
            .put("certificateSha256", fingerprint)

    private fun certificateSha256(pem: String): String {
        val certificate = java.security.cert.CertificateFactory.getInstance("X.509")
            .generateCertificate(pem.byteInputStream())
        return MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            .joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    private fun capabilities(
        hardwareId: String = "sntch-554433221100",
        protocol: Int = 2,
        phase: String = "none",
        ble: Boolean = false,
        reserved: Boolean = false,
    ) = JSONObject()
        .put("ok", true)
        .put("hardwareId", hardwareId)
        .put("protocol", protocol)
        .put("recovery", "idle")
        .put("phase", phase)
        .put("participants", 15)
        .put("studentSlots", 5)
        .put("waitingSlots", 10)
        .put("chunkBytes", 2048)
        .put("activityMaxBytes", 524288)
        .put("submissionMaxBytes", 65536)
        .put("bleEnrollment", ble)
        .put("teacherAssociationReserved", reserved)
        .put("storageHealthy", true)

    @Test
    fun acceptsProvisionedTrustRecordOnlyWhenCertificatePinAndIpSanMatch() {
        val trust = ControllerTrust.parse(trustJson(), certificate("controller-v2/controller-uri-san.pem"))
        assertEquals("sntch-554433221100", trust.hardwareId)
        assertEquals("https://192.168.4.1", trust.origin)
        assertEquals(32, trust.pinBytes.size)
    }

    @Test
    fun trustRequiresExactControllerUriSan() {
        val withoutUriSan = certificate()
        assertThrows(IllegalArgumentException::class.java) {
            ControllerTrust.parse(trustJson(certificatePem = withoutUriSan), withoutUriSan)
        }

        val withDifferentUriSan = certificate("controller-v2/controller-uri-san.pem")
        assertThrows(IllegalArgumentException::class.java) {
            ControllerTrust.parse(
                trustJson(certificatePem = withDifferentUriSan, hardwareId = "another-controller"),
                withDifferentUriSan,
            )
        }
    }

    @Test
    fun rejectsPinAddressAndHardwareIdTrustMismatches() {
        val validCertificate = certificate("controller-v2/controller-uri-san.pem")
        assertThrows(IllegalArgumentException::class.java) {
            ControllerTrust.parse(trustJson(certificatePem = validCertificate, fingerprint = "00".repeat(32)), validCertificate)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ControllerTrust.parse(
                trustJson(certificatePem = validCertificate).put("address", "192.168.4.2"),
                validCertificate,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ControllerTrust.parse(trustJson(certificatePem = validCertificate).put("hardwareId", "bad/id"), validCertificate)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ControllerTrust.parse(trustJson(certificatePem = validCertificate).put("version", 2), validCertificate)
        }
    }

    @Test
    fun capabilitiesEnforceFirmwareIdentityAndIndependentLimits() {
        val value = HardwareCapabilities.parse(capabilities())
        assertEquals(5, value.studentSlots)
        assertEquals(6, value.wifiAssociationLimit)
        assertEquals(10, value.waitingSlots)
        assertEquals("none", value.phase)
        assertFalse(value.bleEnrollment)
        assertFalse(value.teacherAssociationReserved)
        assertFalse(value.pairingOnly)
        assertEquals(HardwareStorageStatus.HEALTHY, value.storageStatus)
        assertTrue(HardwareCapabilities.parse(capabilities().put("pairingOnly", true)).pairingOnly)

        assertThrows(IllegalArgumentException::class.java) {
            HardwareCapabilities.parse(capabilities(hardwareId = "other-device"), "sntch-554433221100")
        }
        assertThrows(IllegalArgumentException::class.java) {
            HardwareCapabilities.parse(capabilities(protocol = 1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            HardwareCapabilities.parse(capabilities(phase = "running"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            HardwareCapabilities.parse(capabilities(ble = true))
        }
        assertThrows(IllegalArgumentException::class.java) {
            HardwareCapabilities.parse(capabilities(reserved = true))
        }
    }

    @Test
    fun missingStorageHealthIsUnknownAndFailsClosedForClassroomActions() {
        val json = capabilities().apply { remove("storageHealthy") }

        val parsed = HardwareCapabilities.parse(json)

        assertEquals(null, parsed.storageHealthy)
        assertEquals(HardwareStorageStatus.UNKNOWN, parsed.storageStatus)
        assertTrue(parsed.pairingOnlyMode)

        val unavailable = HardwareCapabilities.parse(capabilities().put("storageHealthy", false))
        assertEquals(false, unavailable.storageHealthy)
        assertEquals(HardwareStorageStatus.UNAVAILABLE, unavailable.storageStatus)
        assertTrue(unavailable.pairingOnlyMode)
    }

    @Test
    fun capabilitiesRejectNegativeEnvelopeAndInvalidLimits() {
        assertThrows(IllegalArgumentException::class.java) {
            HardwareCapabilities.parse(capabilities().put("ok", false))
        }
        assertThrows(IllegalArgumentException::class.java) {
            HardwareCapabilities.parse(capabilities().put("studentSlots", 6))
        }
    }

    @Test
    fun relayValidatesCredentialsIdentifiersManifestLimitsChunksAndCrcBeforeNetworkUse() {
        val certificatePem = certificate("controller-v2/controller-uri-san.pem")
        val trust = ControllerTrust.parse(trustJson(certificatePem), certificatePem)
        val api = HardwareV2Api(trust)
        val token = "a".repeat(64)

        // These calls fail locally; no approved Wi-Fi network or controller is needed.
        assertThrows(IllegalArgumentException::class.java) {
            api.requestRelayActivity("bad-bearer", "run_1", "activity-1")
        }
        assertThrows(IllegalArgumentException::class.java) {
            api.requestRelayActivity(token, "../run", "activity-1")
        }
        assertThrows(IllegalArgumentException::class.java) {
            api.getRelayActivityManifest(token, "transfer/1")
        }
        assertThrows(IllegalArgumentException::class.java) {
            api.putRelayActivityManifest(token, "transfer-1", "act", "run", 0, 10, "00000000")
        }
        assertThrows(IllegalArgumentException::class.java) {
            api.putRelayActivityManifest(token, "transfer-1", "act", "run", 1, 524289, "00000000")
        }
        assertThrows(IllegalArgumentException::class.java) {
            api.putRelaySubmissionManifest(token, "submission-1", "run", 1, 1, "ABCDEF00")
        }
        assertThrows(IllegalArgumentException::class.java) {
            api.putRelaySubmissionManifest(token, "submission-1", "run", 1, 524289, "00000000")
        }
        assertThrows(IllegalArgumentException::class.java) {
            api.putRelayActivityChunk(token, "transfer-1", 0, ByteArray(0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            api.putRelaySubmissionChunk(token, "submission-1", 256, byteArrayOf(1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            api.putRelaySubmissionChunk(token, "submission-1", 0, ByteArray(2049))
        }
        assertThrows(IllegalArgumentException::class.java) {
            api.completeRelayActivity(token, "transfer-1", "0000000A")
        }
        assertThrows(IllegalArgumentException::class.java) {
            api.confirmRelaySubmissionDelivery(token, "submission-1", "not-a-crc")
        }
    }
}
