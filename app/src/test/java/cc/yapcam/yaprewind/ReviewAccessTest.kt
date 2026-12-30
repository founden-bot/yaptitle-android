package cc.yapcam.yaprewind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewAccessTest {
    private val testSalt = "00112233445566778899aabbccddeeff"
    private val testHash = "ad4bbeef09c7d79326ea8f5e22eaa29f6da3053225893d3ae3bf5eac2a05c439"

    @Test fun normalizeStripsFormattingAndUppercases() {
        assertEquals("TESTABCD1234", ReviewAccess.normalize("  test-abcd 1234 "))
        assertEquals("", ReviewAccess.normalize("  ---  "))
    }

    @Test fun verifyMatchesPbkdf2Vector() {
        assertTrue(ReviewAccess.verify("TEST-ABCD-1234", testSalt, testHash))
        assertTrue(ReviewAccess.verify("test abcd 1234", testSalt, testHash))
        assertTrue(ReviewAccess.verify("TESTABCD1234", testSalt, testHash))
        assertFalse(ReviewAccess.verify("TEST-ABCD-1235", testSalt, testHash))
        assertFalse(ReviewAccess.verify("", testSalt, testHash))
    }

    @Test fun verifyRejectsWrongCodeAgainstAppHash() {
        assertFalse(ReviewAccess.verify(""))
        assertFalse(ReviewAccess.verify("WRONG-CODE-0000"))
    }
}
