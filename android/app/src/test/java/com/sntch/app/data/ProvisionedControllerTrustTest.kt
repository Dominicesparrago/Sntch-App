package com.sntch.app.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProvisionedControllerTrustTest {
    private lateinit var context: Context
    private lateinit var prefs: AppPrefs

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("sntch-device", Context.MODE_PRIVATE)
            .edit().clear().commit()
        prefs = AppPrefs(context)
    }

    @Test
    fun seedsTheProvisionedTrustAssetAndPersistsItsIdentity() {
        seedProvisionedControllerTrust(context, prefs)

        val trust = ControllerTrust.parse(
            JSONObject(prefs.controllerTrustJson),
            prefs.controllerCertificatePem,
        )
        assertEquals("sntch-6809479c9de0", trust.hardwareId)
        assertEquals(trust.hardwareId, prefs.v2HardwareId)
        assertNotNull(trust.pinBytes)
        assertFalse(prefs.controllerCertificatePem.contains("PRIVATE KEY"))
    }

    @Test
    fun preservesTrustExplicitlyConfiguredAfterInitialProvisioning() {
        val existingTrust = """{"version":1,"hardwareId":"operator-selected"}"""
        prefs.controllerTrustJson = existingTrust
        prefs.controllerCertificatePem = "operator-selected-certificate"

        seedProvisionedControllerTrust(context, prefs)

        assertEquals(existingTrust, prefs.controllerTrustJson)
        assertEquals("operator-selected-certificate", prefs.controllerCertificatePem)
    }
}
