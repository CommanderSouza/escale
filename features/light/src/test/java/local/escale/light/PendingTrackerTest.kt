package local.escale.light

import local.escale.light.LightOff.ON_DISMISS
import local.escale.light.LightOff.ON_UNLOCK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingTrackerTest {
    private val t = PendingTracker()
    private fun n(key: String, post: Long, whenMillis: Long) = NotifInfo(key, post, whenMillis)

    @Test fun `newest wins, falls back when removed, empty is null`() {
        t.posted(n("a", 1, 1)); t.posted(n("b", 2, 2))
        assertEquals("b", t.current(ON_DISMISS)?.key)
        t.removed("b")
        assertEquals("a", t.current(ON_DISMISS)?.key)
        t.removed("a")
        assertNull(t.current(ON_DISMISS))
    }

    @Test fun `update with changed when is new`() {
        t.posted(n("a", 1, 1)); t.posted(n("b", 2, 2)); t.posted(n("a", 3, 3))
        assertEquals("a", t.current(ON_DISMISS)?.key)
    }

    @Test fun `silent repost keeps old alertAt`() {
        t.posted(n("a", 1, 1)); t.posted(n("b", 2, 2)); t.posted(n("a", 3, 1))
        assertEquals("b", t.current(ON_DISMISS)?.key)
    }

    @Test fun `unlock hides pending until something new`() {
        t.posted(n("a", 1, 1)); t.markSeen(10)
        assertNull(t.current(ON_UNLOCK))
        assertEquals("a", t.current(ON_DISMISS)?.key)
        t.posted(n("a", 11, 11))
        assertEquals("a", t.current(ON_UNLOCK)?.key)
    }

    @Test fun `reset keeps alertAt for known keys`() {
        t.posted(n("a", 1, 1)); t.markSeen(10)
        t.reset(listOf(n("a", 12, 1)))                // repost, same when
        assertNull(t.current(ON_UNLOCK))
    }

    @Test fun `reset drops missing keys`() {
        t.posted(n("a", 1, 1)); t.reset(emptyList())
        assertNull(t.current(ON_DISMISS))
    }

    @Test fun `reset adds unknown keys as new`() {
        t.markSeen(10); t.reset(listOf(n("a", 12, 12)))
        assertEquals("a", t.current(ON_UNLOCK)?.key)
    }

    // The return value says whether the light changed, so unrelated notification traffic doesn't refresh it

    @Test fun `first notification changes the light`() {
        assertTrue(t.posted(n("a", 1, 1)))
    }

    @Test fun `removing a key that never qualified changes nothing`() {
        t.posted(n("a", 1, 1))
        assertFalse(t.removed("music"))
    }

    @Test fun `silent repost changes nothing`() {
        t.posted(n("a", 1, 1))
        assertFalse(t.posted(n("a", 2, 1)))
    }

    @Test fun `newer notification changes the light`() {
        t.posted(n("a", 1, 1))
        assertTrue(t.posted(n("b", 2, 2)))
    }

    @Test fun `a new one after unlock changes the light`() {
        t.posted(n("a", 1, 1)); t.markSeen(10)
        assertTrue(t.posted(n("b", 11, 11)))           // ON_UNLOCK goes from off to lit
    }

    @Test fun `removing the shown notification changes the light`() {
        t.posted(n("a", 1, 1)); t.posted(n("b", 2, 2))
        assertTrue(t.removed("b"))
    }

    @Test fun `reset with the same notifications changes nothing`() {
        t.posted(n("a", 1, 1))
        assertFalse(t.reset(listOf(n("a", 5, 1))))
    }

    @Test fun `reset that drops the shown notification changes the light`() {
        t.posted(n("a", 1, 1))
        assertTrue(t.reset(emptyList()))
    }
}
