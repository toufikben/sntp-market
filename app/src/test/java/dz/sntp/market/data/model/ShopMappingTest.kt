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

    @Test
    fun `presence hours and pro flag survive mapping`() {
        val dto = ShopDto(
            id = "3",
            name = "z",
            presence = "open",
            presenceUntil = "2026-12-18T17:00:00+00:00",
            isProShop = true,
            hours = listOf(DaySchedule(day = 1, open = "08:00", close = "17:00")),
        )
        val s = dto.toDomain()
        assertEquals("open", s.presence)
        assertEquals("2026-12-18T17:00:00+00:00", s.presenceUntil)
        assertTrue(s.isProShop)
        assertEquals(1, s.hours.size)
        assertEquals("08:00", s.hours.first().open)
    }

    /**
     * The server may omit a shop's week entirely, and an old cached payload
     * from before 0013 has no `hours` key at all. Decoding either must yield an
     * empty list, not a crash on the directory.
     */
    @Test
    fun `shop without hours decodes to an empty week`() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val dto = json.decodeFromString(
            ShopDto.serializer(),
            """{"id":"4","name":"w"}""",
        )
        assertTrue(dto.hours.isEmpty())
        assertFalse(dto.isProShop)
    }
}
