package app.nonnawatch.family

import app.nonnawatch.family.data.HomeLocation
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class DirectionsTest {
    private val phoneLocale: Locale = Locale.getDefault()

    @After
    fun restoreLocale() {
        Locale.setDefault(phoneLocale)
    }

    @Test
    fun linkUsesDotsEvenOnAnItalianPhone() {
        Locale.setDefault(Locale.ITALY) // Italian writes 41,902800: Maps would read that as two numbers

        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=41.902800,12.496400",
            directionsLink(HomeLocation(41.9028, 12.4964)),
        )
    }

    @Test
    fun southAndWestKeepTheirSign() {
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=-33.868800,-151.209300",
            directionsLink(HomeLocation(-33.8688, -151.2093)),
        )
    }
}
