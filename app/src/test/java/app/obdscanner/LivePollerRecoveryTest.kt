package app.obdscanner

import app.obdscanner.data.db.VehicleEntity
import app.obdscanner.domain.eco.TripScore
import app.obdscanner.domain.fuel.FuelMethod
import app.obdscanner.domain.insight.Observation
import app.obdscanner.domain.trip.SegmentEvent
import app.obdscanner.domain.trip.TripEndReason
import app.obdscanner.location.Fix
import app.obdscanner.location.LocationSource
import app.obdscanner.obd.ObdClient
import app.obdscanner.obd.elm.Elm327Session
import app.obdscanner.obd.pid.Pid
import app.obdscanner.obd.sim.ElmEmulator.CanFault
import app.obdscanner.obd.sim.SimClock
import app.obdscanner.obd.sim.SimulatedCar
import app.obdscanner.obd.sim.SimulatedElmLink
import app.obdscanner.session.LinkHealth
import app.obdscanner.session.LivePoller
import app.obdscanner.session.LiveSnapshot
import app.obdscanner.session.TripSink
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The adapter can lose the car's CAN bus while TCP and ATRV stay alive (seen on the reference car after an engine
 * start that followed connecting with the engine off). The poller must recover without ending the trip, and tell
 * that apart from a genuine switch-off. Real session, parser, client and poller; simulated car; fake clock.
 */
class LivePollerRecoveryTest {

    private class Sink : TripSink {
        val events = mutableListOf<SegmentEvent>()
        override suspend fun record(event: SegmentEvent, score: TripScore, method: FuelMethod) { events += event }
        override suspend fun recordObservations(list: List<Observation>) {}
        val tripsEnded get() = events.filterIsInstance<SegmentEvent.TripEnded>()
    }

    private class NoGps : LocationSource { override fun current(): Fix? = null }

    private class Rig {
        var wall = 1_000_000L
        val clock = SimClock(1.0) { wall }
        val car = SimulatedCar(clock)
        val link = SimulatedElmLink(car, latencyMs = 0)
        val client = ObdClient(Elm327Session(link, clock = clock::now, minGapMs = 0), clock::now)
        val sink = Sink()
        val snapshots = mutableListOf<LiveSnapshot>()
        lateinit var poller: LivePoller

        init {
            runBlocking { client.initialize() }
            poller = LivePoller(client, VehicleEntity(id = 1, name = "test"), true, clock::now, NoGps(), sink, onSnapshot = { snapshots += it })
        }

        fun run(seconds: Int) = runBlocking {
            repeat(seconds * 4) {
                wall += 250
                poller.pollOnce()
            }
        }

        val last get() = snapshots.last()
    }

    /** Cold idle (40 s) and then driving in the city, so a trip is in progress. */
    private fun drivingRig() = Rig().apply {
        run(80)
        assertEquals(LinkHealth.OK, last.linkHealth)
        assertTrue("trip in progress", last.segment.tripActive)
        assertTrue(last.v(Pid.RPM)!! > 300)
    }

    @Test fun canErrorWhileDrivingRecoversByAdapterResetAndKeepsTheTrip() {
        val rig = drivingRig()
        val tripStart = rig.last.segment.tripStartMs
        rig.link.emulator.canFault = CanFault.UNTIL_RESET
        rig.run(10)
        assertTrue("noticed the loss", rig.snapshots.any { it.linkHealth == LinkHealth.RECOVERING })
        rig.run(10)
        assertEquals(LinkHealth.OK, rig.last.linkHealth)
        assertTrue(rig.last.v(Pid.RPM) != null)
        assertTrue("trip never ended", rig.sink.tripsEnded.isEmpty())
        assertEquals("same trip continues", tripStart, rig.last.segment.tripStartMs)
    }

    @Test fun canErrorClearedByProtocolSearch() {
        val rig = drivingRig()
        rig.link.emulator.canFault = CanFault.UNTIL_PROTOCOL_SEARCH
        rig.run(20)
        assertEquals(LinkHealth.OK, rig.last.linkHealth)
        assertTrue(rig.sink.tripsEnded.isEmpty())
    }

    @Test fun persistentCanErrorWithEngineRunningKeepsTryingAndKeepsTheTrip() {
        val rig = drivingRig()
        rig.link.emulator.canFault = CanFault.PERSISTENT
        rig.run(30)
        assertEquals("voltage says the engine still runs", LinkHealth.LOST_WHILE_RUNNING, rig.last.linkHealth)
        assertTrue(rig.last.recoveryAttempts >= 2)
        assertTrue("trip kept while trying", rig.sink.tripsEnded.isEmpty())
        // The adapter comes back to its senses (e.g. after being re-plugged).
        rig.link.emulator.canFault = CanFault.NONE
        rig.run(20)
        assertEquals(LinkHealth.OK, rig.last.linkHealth)
        assertTrue(rig.sink.tripsEnded.isEmpty())
    }

    @Test fun genuineEngineOffSettlesCalmlyAndClosesTheTrip() {
        val rig = drivingRig()
        rig.car.parked = true // ignition off: the car stops answering and the alternator stops charging
        rig.run(30)
        assertEquals(LinkHealth.ENGINE_OFF, rig.last.linkHealth)
        val ended = rig.sink.tripsEnded
        assertEquals(1, ended.size)
        assertEquals(TripEndReason.ENGINE_OFF, ended.single().trip.endReason)
        assertFalse(rig.last.segment.tripActive)
        // Calm waiting: no further trips are invented while it waits.
        rig.run(30)
        assertEquals(1, rig.sink.tripsEnded.size)
        assertEquals(LinkHealth.ENGINE_OFF, rig.last.linkHealth)
    }

    @Test fun pollingStaysWithinTheRequestBudget() {
        val rig = Rig()
        val before = rig.client.session.commandsSent
        rig.run(120)
        val perSecond = (rig.client.session.commandsSent - before) / 120.0
        // One request per 250 ms slot at most (≈4/s); the old loop sent ~20/s.
        assertTrue("rate was $perSecond/s", perSecond <= 4.1)
        assertTrue("still reads the car", rig.last.v(Pid.SPEED) != null && rig.last.v(Pid.RPM) != null)
    }

    @Test fun eachDropIsLoggedWithTimeRequestsAndRate() {
        val rig = drivingRig()
        rig.link.emulator.canFault = CanFault.UNTIL_RESET
        rig.run(20)
        val m = rig.client.session.log.milestones.value.map { it.text }
        assertTrue(m.toString(), m.any { it.startsWith("DROP #1: car stopped answering after") && it.contains("requests (") && it.contains("/s)") })
        assertTrue(m.toString(), m.any { it.startsWith("RECOVERED #1 after") && it.contains("adapter reset") })
    }

    @Test fun adapterReconnectContinuesTheSameTripWithTheGapMarked() = runBlocking {
        val rig = drivingRig()
        val tripStart = rig.last.segment.tripStartMs
        // WiFi/TCP drops: the session controller tells the poller, then reconnects 40 s later with a fresh client.
        rig.poller.adapterLost("Connection reset")
        assertEquals(LinkHealth.RECOVERING, rig.last.linkHealth)
        rig.wall += 40_000
        val newClient = ObdClient(Elm327Session(SimulatedElmLink(rig.car, latencyMs = 0), clock = rig.clock::now, minGapMs = 0), rig.clock::now)
        newClient.initialize()
        rig.poller.attach(newClient)
        rig.run(30)
        assertEquals(LinkHealth.OK, rig.last.linkHealth)
        assertEquals("same trip", tripStart, rig.last.segment.tripStartMs)
        assertEquals(1, rig.last.segment.tripGapCount)
        assertTrue(rig.last.segment.tripGapMs >= 40_000)
        assertTrue(rig.sink.tripsEnded.isEmpty())
    }

    @Test fun outageLongerThan15MinutesClosesTheTripHonestly() {
        val rig = drivingRig()
        rig.link.emulator.canFault = CanFault.PERSISTENT
        rig.run(20)
        assertEquals(LinkHealth.LOST_WHILE_RUNNING, rig.last.linkHealth)
        rig.wall += 16 * 60_000L
        rig.run(2)
        assertEquals(TripEndReason.DATA_GAP, rig.sink.tripsEnded.single().trip.endReason)
    }

    @Test fun guardianNeverUsesAdapterVoltageAlone() {
        val rig = drivingRig()
        // The simulated car reports PID 42, so the dashboard voltage is the car's own reading.
        assertFalse(rig.last.voltageFromAdapter)
        assertTrue(rig.last.alerts.none { it.type.name.contains("BATTERY") || it.type.name.contains("CHARG") })
    }
}
