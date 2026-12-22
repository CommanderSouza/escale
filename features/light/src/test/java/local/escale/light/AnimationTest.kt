package local.escale.light

import local.escale.light.render.PULSE_DARK_MS
import local.escale.light.render.PULSE_PERIOD_MS
import local.escale.light.render.RIPPLE_PERIOD_MS
import local.escale.light.render.ROTATE_PERIOD_MS
import local.escale.light.render.FRAME_MS
import local.escale.light.render.animFrame
import local.escale.light.render.animPhase
import local.escale.light.render.effectiveAnimation
import local.escale.light.render.framesPer
import local.escale.light.render.glowAlpha
import local.escale.light.render.glowRadius
import local.escale.light.render.pulseAlpha
import local.escale.light.render.pulseFor
import local.escale.light.render.pulseFrameDelay
import local.escale.light.render.RIPPLE_SPREAD
import local.escale.light.render.rippleRadius
import local.escale.light.render.rippleWaves
import local.escale.light.render.RADAR_PERIOD_MS
import local.escale.light.render.RADAR_SPREAD
import local.escale.light.render.radarRadius
import local.escale.light.render.radarWaves
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationTest {
    @Test fun `dot motion becomes pulse`() {
        assertEquals(Animation.PULSE, effectiveAnimation(Style.DOT, Animation.MOTION))
        assertEquals(Animation.MOTION, effectiveAnimation(Style.RING, Animation.MOTION))
        assertEquals(Animation.MOTION, effectiveAnimation(Style.EDGES, Animation.MOTION))
        assertEquals(Animation.OFF, effectiveAnimation(Style.DOT, Animation.OFF))
    }

    @Test fun `ripple is always in motion`() {
        for (a in Animation.entries) assertEquals(Animation.MOTION, effectiveAnimation(Style.RIPPLE, a))
    }

    @Test fun `ripple keeps the owner's timing`() {
        assertEquals(2840L, RIPPLE_PERIOD_MS)
    }

    @Test fun `ripple rings are born small at full brightness, then grow and fade`() {
        val first = rippleWaves(0).single()
        assertEquals(0f, first.growth, 0.001f)
        assertEquals(1f, first.alpha, 0.001f)
        val later = rippleWaves(700)
        assertTrue(later.size >= 2)
        assertTrue(later.zipWithNext().all { (old, young) -> old.growth > young.growth && old.alpha < young.alpha })
    }

    @Test fun `ripple rings go from the first ring out to the spread, so every size looks the same`() {
        assertEquals(40f, rippleRadius(40f, 0f), 0.001f)
        assertEquals(40f * RIPPLE_SPREAD, rippleRadius(40f, 1f), 0.001f)
        assertEquals(rippleRadius(40f, 0.5f) * 3, rippleRadius(120f, 0.5f), 0.001f)
    }

    @Test fun `ripple is dark during the pause and starts again after it`() {
        assertTrue(rippleWaves(RIPPLE_PERIOD_MS - 1).isEmpty())
        assertEquals(1f, rippleWaves(RIPPLE_PERIOD_MS).single().alpha, 0.001f)
    }

    @Test fun `radar is always in motion`() {
        for (a in Animation.entries) assertEquals(Animation.MOTION, effectiveAnimation(Style.RADAR, a))
    }

    @Test fun `radar keeps the owner's timing`() {
        assertEquals(1995L, RADAR_PERIOD_MS)
    }

    @Test fun `radar arcs are born small at full brightness, then grow and fade`() {
        val first = radarWaves(0).single()
        assertEquals(0f, first.growth, 0.001f)
        assertEquals(1f, first.alpha, 0.001f)
        val later = radarWaves(500)
        assertTrue(later.size >= 2)
        assertTrue(later.zipWithNext().all { (old, young) -> old.growth > young.growth && old.alpha < young.alpha })
    }

    @Test fun `radar arcs go from the first arc out to the spread, so every size looks the same`() {
        assertEquals(40f, radarRadius(40f, 0f), 0.001f)
        assertEquals(40f * RADAR_SPREAD, radarRadius(40f, 1f), 0.001f)
        assertEquals(radarRadius(40f, 0.5f) * 3, radarRadius(120f, 0.5f), 0.001f)
    }

    @Test fun `radar is dark during the pause and starts again after it`() {
        assertTrue(radarWaves(RADAR_PERIOD_MS - 1).isEmpty())
        assertEquals(1f, radarWaves(RADAR_PERIOD_MS).single().alpha, 0.001f)
    }

    @Test fun `pulse fades fully out, holds black, fades back`() {
        val fade = (PULSE_PERIOD_MS - PULSE_DARK_MS) / 2
        assertEquals(1f, pulseAlpha(0), 0.001f)
        assertEquals(0f, pulseAlpha(fade), 0.001f)
        assertEquals(0f, pulseAlpha(fade + PULSE_DARK_MS / 2), 0.001f)
        assertEquals(0f, pulseAlpha(fade + PULSE_DARK_MS - 1), 0.01f)
        assertEquals(1f, pulseAlpha(PULSE_PERIOD_MS), 0.001f)
    }

    @Test fun `default pulse is the old one`() {
        for (t in 0L until 9000L step 37) assertEquals(pulseAlpha(t), pulseAlpha(t, Pulse()), 0f)
        assertEquals(PULSE_PERIOD_MS, Pulse().periodMs)
        assertEquals(0L, Pulse().pauseMs)
    }

    @Test fun `a faster pulse scales the whole blink`() {
        val p = Pulse(periodMs = 1000)
        assertEquals(1f, pulseAlpha(0, p), 0.001f)
        assertEquals(0f, pulseAlpha(500, p), 0.001f)                           // middle of the dark hold
        assertEquals(1f, pulseAlpha(1000, p), 0.001f)
        assertEquals(pulseAlpha(1000, Pulse()), pulseAlpha(250, p), 0.001f)  // same shape, a quarter the time
    }

    @Test fun `bursts blink the set number of times, then stay dark for the pause`() {
        val p = Pulse(periodMs = 1000, blinks = 3, pauseMs = 5000)
        val fade = (1000 - 1000 * PULSE_DARK_MS / PULSE_PERIOD_MS) / 2
        assertEquals(1f, pulseAlpha(0, p), 0.001f)
        assertEquals(1f, pulseAlpha(1000, p), 0.001f)
        assertEquals(1f, pulseAlpha(2000, p), 0.001f)                          // third and last blink
        assertEquals(0f, pulseAlpha(2000 + fade, p), 0.001f)                   // it fades out and the pause begins
        assertEquals(0f, pulseAlpha(3000, p), 0f)                              // where a fourth blink would be
        assertEquals(0f, pulseAlpha(2000 + fade + 4999, p), 0f)
        assertEquals(1f, pulseAlpha(2000 + fade + 5000, p), 0.001f)            // next burst
    }

    @Test fun `frames run during a burst and wait out the pause`() {
        val p = Pulse(periodMs = 1000, blinks = 2, pauseMs = 10_000)
        val burst = 1000 + (1000 - 1000 * PULSE_DARK_MS / PULSE_PERIOD_MS) / 2
        assertEquals(FRAME_MS, pulseFrameDelay(0, p))
        assertEquals(FRAME_MS, pulseFrameDelay(burst - 1, p))
        assertEquals(10_000L, pulseFrameDelay(burst, p))
        assertEquals(4_000L, pulseFrameDelay(burst + 6_000, p))
        assertEquals(FRAME_MS, pulseFrameDelay(burst + 10_000, p))
        assertEquals(FRAME_MS, pulseFrameDelay(123_456, Pulse()))              // no pause: always frames
    }

    @Test fun `no step flashes more than 3 times a second`() {
        // Where flashing can trigger photosensitive seizures (WCAG 2.3.1)
        assertTrue(PULSE_PERIODS.all { it * 3 >= 1000 })
        assertTrue(Pulse().periodMs in PULSE_PERIODS)
    }

    @Test fun `only Pulse uses the pulse settings, dot motion keeps the old pulse`() {
        val custom = Pulse(periodMs = 500, blinks = 2, pauseMs = 60_000)
        assertEquals(custom, pulseFor(LightConfig(animation = Animation.PULSE, pulse = custom)))
        assertEquals(Pulse(), pulseFor(LightConfig(style = Style.DOT, animation = Animation.MOTION, pulse = custom)))
    }

    @Test fun `frame counts whole frames and wraps after a lap`() {
        val frames = framesPer(ROTATE_PERIOD_MS)
        assertEquals(60, frames)                                               // the comet's 12 segments are a fifth
        assertEquals(0, animFrame(0, ROTATE_PERIOD_MS))
        assertEquals(0, animFrame(FRAME_MS - 1, ROTATE_PERIOD_MS))
        assertEquals(1, animFrame(FRAME_MS, ROTATE_PERIOD_MS))
        assertEquals(frames - 1, animFrame(frames * FRAME_MS - 1, ROTATE_PERIOD_MS))
        assertEquals(0, animFrame(frames * FRAME_MS, ROTATE_PERIOD_MS))
    }

    @Test fun `glow scales with thickness within bounds`() {
        assertEquals(4f, glowRadius(1f), 0.001f)
        assertEquals(6f, glowRadius(2f), 0.001f)
        assertEquals(24f, glowRadius(20f), 0.001f)
    }

    @Test fun `aod glow is tighter and full strength`() {
        assertEquals(5f, glowRadius(5f, aod = true), 0.001f)
        assertEquals(4f, glowRadius(1f, aod = true), 0.001f)
        assertEquals(1f, glowAlpha(aod = true), 0.001f)
        assertEquals(0.7f, glowAlpha(aod = false), 0.001f)
    }

    @Test fun `rotation is quick`() = assertEquals(true, local.escale.light.render.ROTATE_PERIOD_MS <= 2000L)

    @Test fun `phase repeats exactly every cycle`() {
        for (t in 0L until 3000L step 7) assertEquals(animPhase(t, 1500), animPhase(t + 1500 * 41, 1500))
    }

    @Test fun `phase steps by whole frames within the cycle`() {
        val phases = (0L until 1500L).map { animPhase(it, 1500) }.toSet()
        assertTrue(phases.all { it % FRAME_MS == 0L && it < 1500 })
        assertEquals(1500 / FRAME_MS + 1, phases.size.toLong())               // 0, 33, …, 1485: one shape per frame
    }

    @Test fun `phase never runs ahead of the clock`() {
        for (t in 0L until 1500L) assertTrue(animPhase(t, 1500) in t - FRAME_MS + 1..t)
    }
}
