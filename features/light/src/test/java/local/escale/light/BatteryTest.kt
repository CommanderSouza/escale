package local.escale.light

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryTest {
    @Test fun `level percent`() {
        assertEquals(37, levelPercent(37, 100)); assertEquals(100, levelPercent(150, 100))
        assertNull(levelPercent(-1, 100)); assertNull(levelPercent(5, 0))
    }
    @Test fun `unplugged has no charge`() = assertNull(chargeState(0, 50, 100, -1))
    @Test fun `bad readings have no charge`() { assertNull(chargeState(1, -1, 100, -1)); assertNull(chargeState(1, 50, 0, -1)) }
    @Test fun `full at 100`() = assertEquals(Charge(100, true), chargeState(2, 150, 100, -1))
    @Test fun `full at the 80 limit`() = assertEquals(Charge(80, true), chargeState(2, 80, 100, 4))
    @Test fun `not full below the limit`() = assertEquals(Charge(79, false), chargeState(2, 79, 100, 4))
    @Test fun `80 without the limit is not full`() { assertEquals(Charge(80, false), chargeState(2, 80, 100, 1)); assertEquals(Charge(80, false), chargeState(2, 80, 100, -1)) }
    @Test fun `colour by level`() {
        assertEquals(0xFF922820.toInt(), batteryColour(19)); assertEquals(0xFF997404.toInt(), batteryColour(20))
        assertEquals(0xFF997404.toInt(), batteryColour(49)); assertEquals(0xFF2E6930.toInt(), batteryColour(50))
    }
    @Test fun `fill rises holds and tops up`() {
        assertEquals(0f, batteryFillFraction(0, 40), 1e-4f)
        assertEquals(0.2f, batteryFillFraction(750, 40), 1e-4f)
        assertEquals(0.4f, batteryFillFraction(1500, 40), 1e-4f)
        assertEquals(0.4f, batteryFillFraction(4499, 40), 1e-4f)
        assertEquals(0.7f, batteryFillFraction(5000, 40), 1e-4f)
        assertEquals(0f, batteryFillFraction(5500, 40), 1e-4f)
        assertEquals(0.2f, batteryFillFraction(5500 + 750, 40), 1e-4f)
    }
    @Test fun `fill at a fraction`() {
        val b = batteryIcon(1000, 2000, 1f, Offset(0, 0))
        assertEquals(Box(492f, 1914f, 508f, 1944f), b.body)
        assertEquals(Box(497f, 1912f, 503f, 1914f), b.cap)
        assertEquals(Box(494.5f, 1929f, 505.5f, 1941.5f), b.fillAt(0.5f))
        assertEquals(1916.5f, b.fillAt(1f)!!.top); assertEquals(1916.5f, b.fillAt(1.5f)!!.top)
        assertNull(b.fillAt(0f))
    }
    @Test fun `bolt centred in the body`() =
        assertEquals(Box(496.5f, 1923f, 503.5f, 1935f), batteryIcon(1000, 2000, 1f, Offset(0, 0)).bolt)
    @Test fun offsetMovesEverything() {
        val b = batteryIcon(1000, 2000, 1f, Offset(3, -2))
        assertEquals(Box(495f, 1912f, 511f, 1942f), b.body)
        assertEquals(Box(500f, 1910f, 506f, 1912f), b.cap)
    }
    @Test fun scalesWithDensity() = assertEquals(Box(484f, 1828f, 516f, 1888f), batteryIcon(1000, 2000, 2f, Offset(0, 0)).body)
}
