package dz.sntp.market.ui

/** Client-side guard to spare a round trip; the Edge function validates again. */
fun validateShopInput(name: String, lat: Double?, lng: Double?, phone: String?): String? = when {
    name.isBlank() || name.length > 120 -> "invalid_name"
    (lat == null) != (lng == null) -> "incomplete_location"
    lat != null && (lat !in -90.0..90.0 || lng!! !in -180.0..180.0) -> "bad_location"
    phone != null && phone.length > 32 -> "bad_phone"
    else -> null
}
