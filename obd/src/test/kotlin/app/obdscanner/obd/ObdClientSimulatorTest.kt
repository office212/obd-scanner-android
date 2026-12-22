package app.obdscanner.obd

import app.obdscanner.obd.dtc.DtcKind
import app.obdscanner.obd.elm.Elm327Session
import app.obdscanner.obd.elm.ObdProtocol
import app.obdscanner.obd.pid.Pid
import app.obdscanner.obd.sim.SimClock
import app.obdscanner.obd.sim.SimulatedCar
import app.obdscanner.obd.sim.SimulatedElmLink
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** End-to-end: real session, parser and client against the ELM327 emulator. */
class ObdClientSimulatorTest {
    private fun client(): Pair<ObdClient, SimulatedCar> {
        val clock = SimClock(1.0)
        val car = SimulatedCar(clock)
        return ObdClient(Elm327Session(SimulatedElmLink(car, latencyMs = 0), clock = clock::now), clock::now) to car
    }

    @Test fun initializeReadsProtocolPidsAndVin() = runBlocking {
        val (c, car) = client()
        val steps = mutableListOf<InitStep>()
        val info = c.initialize { steps += it }
        assertEquals(ObdProtocol.ISO_15765_4_CAN_11_500, info.protocol)
        assertEquals("ELM327 v2.1", info.version)
        assertEquals(car.vin, info.vin)
        assertTrue(Pid.MAF.code in info.supportedPids)
        assertTrue(Pid.FUEL_LEVEL.code in info.supportedPids)
        assertTrue(Pid.ENGINE_FUEL_RATE.code !in info.supportedPids)
        assertTrue(steps.all { it.ok })
    }

    @Test fun readsLivePids() = runBlocking {
        val (c, _) = client()
        c.initialize()
        assertNotNull(c.readPid(Pid.RPM))
        assertNotNull(c.readPid(Pid.COOLANT_TEMP))
        assertEquals(null, c.readPid(Pid.ENGINE_FUEL_RATE))
    }

    @Test fun readsDtcsFreezeFrameAndClears() = runBlocking {
        val (c, _) = client()
        c.initialize()
        val report = c.readAllDtcs()
        assertEquals(listOf("P0171"), report.stored.map { it.code })
        assertEquals("7E8", report.stored.single().ecu)
        assertTrue(report.pending.isEmpty())
        assertEquals(listOf("P0171"), report.permanent.map { it.code })
        val ff = c.readFreezeFrame()!!
        assertEquals("P0171", ff.triggerDtc)
        assertEquals(2210.0, ff.values.first { it.pid == Pid.RPM }.value, 0.5)
        val readiness = c.readReadiness()!!
        assertTrue(readiness.milOn)
        assertEquals(1, readiness.incomplete.size)

        assertTrue(c.clearDtcs().isOk)
        assertTrue(c.readDtcs(DtcKind.STORED).first.isEmpty())
        val after = c.readReadiness()!!
        assertTrue(!after.milOn)
        assertEquals(after.supported.count { !it.monitor.continuous }, after.incomplete.size)
    }
}
