package dz.sntp.market.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddShopValidationTest {
    @Test
    fun `blank or overlong name is rejected`() {
        assertEquals("invalid_name", validateShopInput(" ", null, null, null))
        assertEquals("invalid_name", validateShopInput("x".repeat(121), null, null, null))
    }

    @Test
    fun `one coordinate without the other is rejected`() {
        assertEquals("incomplete_location", validateShopInput("shop", 36.7, null, null))
    }

    @Test
    fun `out of range coordinates are rejected`() {
        assertEquals("bad_location", validateShopInput("shop", 91.0, 3.2, null))
        assertEquals("bad_location", validateShopInput("shop", 36.7, 181.0, null))
    }

    @Test
    fun `overlong phone is rejected`() {
        assertEquals("bad_phone", validateShopInput("shop", null, null, "x".repeat(33)))
    }

    @Test
    fun `valid input returns null`() {
        assertNull(validateShopInput("محل", 36.7, 3.2, "+213550000000"))
        assertNull(validateShopInput("محل", null, null, null))
    }
}
