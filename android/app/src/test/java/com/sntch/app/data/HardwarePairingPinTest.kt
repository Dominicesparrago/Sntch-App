package com.sntch.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwarePairingPinTest {
    @Test
    fun acceptsOnlyEightCharactersFromControllerAlphabet() {
        assertTrue(isValidHardwarePairingPin("ABCDEFGH"))
        assertTrue(isValidHardwarePairingPin("23456789"))
        assertTrue(isValidHardwarePairingPin("ABCD2345"))
    }

    @Test
    fun rejectsWrongLengthAndAmbiguousOrUnsupportedCharacters() {
        listOf(
            "",
            "ABCDEFG",
            "ABCDEFGHI",
            "ABCD0EFG",
            "ABCD1EFG",
            "ABCDIOUG",
            "abcd2345",
        ).forEach { assertFalse("$it should not be accepted", isValidHardwarePairingPin(it)) }
    }
}
