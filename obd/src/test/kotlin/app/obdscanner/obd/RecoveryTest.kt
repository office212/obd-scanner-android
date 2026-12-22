package app.obdscanner.obd

import app.obdscanner.obd.elm.Elm327Session
import app.obdscanner.obd.pid.Pid
import app.obdscanner.obd.sim.ElmEmulator.CanFault
import app.obdscanner.obd.sim.SimClock
import app.obdscanner.obd.sim.SimulatedCar
import app.obdscanner.obd.sim.SimulatedElmLink
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The adapter keeps TCP and ATRV alive but loses the CAN side (seen once on the real car after an engine start). */
class RecoveryTest {
    private fun setup(): Triple<ObdClient, SimulatedElmLink, SimulatedCar> {
        val clock = SimClock(1.0)
        val car = SimulatedCar(clock)
        val link = SimulatedElmLink(car, latencyMs = 0)
        return Triple(ObdClient(Elm327Session(link, clock = clock::now, minGapMs = 0), clock::now), link, car)
    }

    @Test fun canErrorClearedByProtocolSearch() = runBlocking {
        val (c, link, _) = setup()
        c.initialize()
        link.emulator.canFault = CanFault.UNTIL_PROTOCOL_SEARCH
        assertNull(c.readPid(Pid.RPM))
        assertTrue(c.busErrorsInRow >= 1)
        assertNotNull("adapter itself still answers", c.readBatteryVoltage())
        assertEquals(ObdClient.Recovery.PROTOCOL_SEARCH, c.recover())
        assertNotNull(c.readPid(Pid.RPM))
        assertEquals(0, c.busErrorsInRow)
    }

    @Test fun canErrorNeedingAdapterReset() = runBlocking {
        val (c, link, _) = setup()
        c.initialize()
        link.emulator.canFault = CanFault.UNTIL_RESET
        assertNull(c.readPid(Pid.SPEED))
        assertEquals(ObdClient.Recovery.ADAPTER_RESET, c.recover())
        assertNotNull(c.readPid(Pid.SPEED))
    }

    @Test fun persistentFaultReportsFailure() = runBlocking {
        val (c, link, _) = setup()
        c.initialize()
        link.emulator.canFault = CanFault.PERSISTENT
        assertEquals(ObdClient.Recovery.FAILED, c.recover())
        assertNull(c.readPid(Pid.RPM))
    }

    @Test fun carSwitchedOffCannotBeRecovered() = runBlocking {
        val (c, _, car) = setup()
        c.initialize()
        car.parked = true
        assertEquals(ObdClient.Recovery.FAILED, c.recover())
    }
}
