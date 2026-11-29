package dz.sntp.market.data.model

import dz.sntp.market.data.repo.toDomain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShopMappingTest {
    @Test
    fun `dto lat lng survive mapping`() {
        val dto = ShopDto(id = "1", name = "x", lat = 36.7, lng = 3.2)
        val s = dto.toDomain()
        assertEquals(36.7, s.lat!!, 0.0)
        assertEquals(3.2, s.lng!!, 0.0)
        assertTrue(s.hasLocation)
    }

    @Test
    fun `missing coordinates mean no location`() {
        val s = ShopDto(id = "2", name = "y", lat = 36.7, lng = null).toDomain()
        assertFalse(s.hasLocation)
    }
}
