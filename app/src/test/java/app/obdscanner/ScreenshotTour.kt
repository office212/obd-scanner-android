package app.obdscanner

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.obdscanner.data.db.FillUpEntity
import app.obdscanner.data.db.VehicleEntity
import app.obdscanner.domain.eco.CoachSample
import app.obdscanner.domain.eco.EcoCoach
import app.obdscanner.domain.units.UnitSystem
import app.obdscanner.domain.fuel.EngineInputs
import app.obdscanner.domain.fuel.FuelMethod
import app.obdscanner.domain.fuel.FuelRateEstimator
import app.obdscanner.domain.fuel.FuelSpec
import app.obdscanner.domain.trip.DriveSample
import app.obdscanner.domain.trip.TripSegmenter
import app.obdscanner.obd.ObdClient
import app.obdscanner.obd.elm.Elm327Session
import app.obdscanner.obd.pid.Pid
import app.obdscanner.obd.sim.SimClock
import app.obdscanner.obd.sim.SimulatedCar
import app.obdscanner.obd.sim.SimulatedElmLink
import app.obdscanner.session.ConnectionReport
import app.obdscanner.session.TripRecorder
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Drives the real app (real Room DB, real session controller, real ELM327 emulator) through every screen
 * and captures screenshots for the PR / README. Run with:
 *   ./gradlew :app:recordRoborazziDebug -Pscreenshots=true --tests '*ScreenshotTour*'
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-night-xxhdpi")
class ScreenshotTour {
    @get:Rule val compose = createEmptyComposeRule()

    private val dir by lazy { File(System.getProperty("screenshotDir") ?: "build/screenshots").apply { mkdirs() } }
    private fun shot(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(dir, "$name.png").path)
    }

    private fun waitText(text: String, timeoutMs: Long = 30_000) {
        try {
            compose.waitUntil(timeoutMs) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            shot("FAILED_waiting_for_" + text.filter { it.isLetterOrDigit() })
            val app = ApplicationProvider.getApplicationContext<ObdApp>()
            File(dir, "FAILED_log.txt").writeText("state=" + app.container.session.state.value + "\n" + app.container.session.log.export())
            throw e
        }
    }

    private fun click(text: String) = compose.onAllNodesWithText(text).onFirst().performClick()

    /** Records realistic simulated history straight through the domain pipeline (fast, fake clock). */
    private fun seedHistory(app: ObdApp, vehicle: VehicleEntity, startWall: Long) = runBlocking {
        var wall = startWall
        val clock = SimClock(1.0) { wall }
        val car = SimulatedCar(clock)
        val client = ObdClient(Elm327Session(SimulatedElmLink(car, 0), clock = clock::now, minGapMs = 0), clock::now)
        client.initialize()
        val est = FuelRateEstimator(FuelSpec(displacementL = 2.0))
        val seg = TripSegmenter()
        val coach = EcoCoach()
        val recorder = TripRecorder(app.container.db, vehicle)
        repeat(17 * 60 * 2) {
            wall += 500
            val rpm = client.readPid(Pid.RPM)?.value
            val speed = client.readPid(Pid.SPEED)?.value ?: 0.0
            val maf = client.readPid(Pid.MAF)?.value
            val st = client.readPid(Pid.FUEL_SYSTEM_STATUS)?.raw?.get(0)
            val running = rpm != null && rpm > 300
            val lph = est.estimate(EngineInputs(rpm, speed, mafGs = maf, stftPct = 3.0, ltftPct = 11.0, fuelSystemStatus = st)).litersPerHour
            coach.onSample(CoachSample(wall, speed, rpm ?: 0.0, null, lph, st == 4))
            seg.onSample(DriveSample(wall, speed, running, if (running) lph else 0.0, car.lat, car.lon)).forEach { recorder.record(it, coach.score(), FuelMethod.MAF) }
        }
        seg.finish().forEach { recorder.record(it, coach.score(), FuelMethod.MAF) }
    }

    @Test
    @Config(qualifiers = "iw-rIL-w412dp-h915dp-night-xxhdpi")
    fun tourHebrew() {
        assumeTrue(System.getProperty("screenshots") == "true")
        val app = ApplicationProvider.getApplicationContext<ObdApp>()
        val vehicle = runBlocking {
            val id = app.container.db.vehicles().insert(
                VehicleEntity(name = "רכב מדומה", make = "Simulator", year = 2024, tankLiters = 55.0, weightKg = 1550.0,
                    isSimulator = true, fuelPricePerLiter = 7.4, colorArgb = 0xFF9C8CFF.toInt()),
            )
            // Start with simulator OFF: on Robolectric there is no adapter WiFi, so the real failure path shows.
            app.container.settings.update { it.copy(simulator = false, simulatorSpeed = 4.0, activeVehicleId = id, units = UnitSystem.METRIC, currencySymbol = "₪") }
            app.container.db.vehicles().get(id)!!
        }
        seedHistory(app, vehicle, System.currentTimeMillis() - 3 * 3_600_000L)
        fun tapHe(text: String) = compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and hasText(text, substring = true)).onFirst().performClick()
        ActivityScenario.launch(MainActivity::class.java).use {
            waitText("התחבר")
            tapHe("התחבר")
            tapHe("עוד"); tapHe("אבחון חיבור")
            waitText("הטלפון לא מחובר לרשת WiFi", 30_000)
            shot("he_04_connection_failed")
            app.container.session.disconnect()
            runBlocking { app.container.settings.update { it.copy(simulator = true) } }
            compose.onNodeWithContentDescription("חזרה").performClick()
            tapHe("בזמן אמת")
            waitText("התחבר")
            compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and hasText("התחבר", substring = true)).onFirst().performClick()
            Thread.sleep(15_000)
            shot("he_01_dashboard")
            compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and hasText("נסיעות", substring = true)).onFirst().performClick()
            Thread.sleep(1_000); shot("he_02_trips")
            compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and hasText("אבחון", substring = true)).onFirst().performClick()
            Thread.sleep(500)
            compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and hasText("סריקת", substring = true)).onFirst().performClick()
            waitText("P0171", 60_000); shot("he_03_codes")
            tapHe("עוד"); tapHe("אבחון חיבור"); waitText("איפוס המתאם")
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("הפרוטוקול שנמצא", substring = true))
            shot("he_05_connection_steps")
            app.container.session.disconnect()
        }
    }

    @Test
    fun tour() {
        assumeTrue(System.getProperty("screenshots") == "true")
        val app = ApplicationProvider.getApplicationContext<ObdApp>()
        val now = System.currentTimeMillis()
        val vehicle = runBlocking {
            val id = app.container.db.vehicles().insert(
                VehicleEntity(name = "Simulated car", make = "Simulator", model = "Demo", year = 2024, tankLiters = 55.0, weightKg = 1550.0,
                    isSimulator = true, fuelPricePerLiter = 0.92, colorArgb = 0xFF9C8CFF.toInt()),
            )
            app.container.settings.update { it.copy(simulator = true, simulatorSpeed = 4.0, activeVehicleId = id, units = UnitSystem.IMPERIAL, currencySymbol = "$") }
            app.container.db.vehicles().get(id)!!
        }
        val midnight = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0) }.timeInMillis
        for (daysAgo in listOf(3, 2, 1)) seedHistory(app, vehicle, midnight - daysAgo * 86_400_000L + 8 * 3_600_000L)
        seedHistory(app, vehicle, now - 3 * 3_600_000L)
        runBlocking {
            app.container.db.fillUps().insert(FillUpEntity(vehicleId = vehicle.id, timeMs = now - 20 * 86_400_000L, liters = 41.0, totalCost = 37.9, odometerKm = 52_100.0))
            app.container.db.fillUps().insert(FillUpEntity(vehicleId = vehicle.id, timeMs = now - 6 * 86_400_000L, liters = 38.2, totalCost = 35.3, odometerKm = 52_610.0))
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            waitText("Connect")
            shot("00_not_connected")
            click("Connect")
            waitText("Connected", 60_000)
            Thread.sleep(12_000)
            compose.mainClock.advanceTimeBy(500)
            shot("01_dashboard_live")
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("True total"))
            shot("02_dashboard_today")

            click("Trips"); waitText("Idling stop"); shot("03_trips_day")
            click("Week"); Thread.sleep(500); shot("04_trips_week")
            click("Day")
            compose.onAllNodesWithText("MPG", substring = true).onFirst()
            compose.onAllNodes(androidx.compose.ui.test.hasClickAction() and hasText("–", substring = true)).onFirst().performClick()
            waitText("Trip details"); shot("05_trip_detail")
            compose.onNodeWithContentDescription("Back").performClick()

            click("Fuel"); waitText("Calibration"); shot("06_fuel")

            click("Diagnose"); click("Scan for codes"); waitText("P0171", 60_000); shot("07_codes")
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("Clear codes"))
            shot("08_freeze_frame")
            click("Clear codes"); waitText("Clear trouble codes?"); shot("09_clear_confirm"); click("Cancel")
            click("Emissions"); click("Read readiness"); waitText("New York", 60_000); waitText("Read readiness"); shot("10_readiness")
            click("Health"); Thread.sleep(500); shot("11_health")

            click("More"); shot("12_more")
            click("Connection diagnostics"); waitText("Connection steps"); click("Show checklist"); waitText("Simulator mode is ON"); shot("13_connection")
            runBlocking {
                val report = ConnectionReport.build(app, app.container.session, app.container.settings.current())
                File(dir.parentFile, "sample-connection-report-simulator.txt").writeText(report)
            }
            compose.onNodeWithContentDescription("Back").performClick()
            click("Vehicles"); waitText("Simulated car"); shot("14_vehicles")
            click("Simulated car"); waitText("Odometer"); shot("15_vehicle_edit")
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithContentDescription("Back").performClick()
            click("Performance"); Thread.sleep(1_000); shot("16_performance")
            compose.onNodeWithContentDescription("Back").performClick()
            click("HUD mode"); Thread.sleep(1_000); shot("17_hud")
            click("Exit HUD")
            click("Expert terminal"); shot("18_terminal_warning")
            click("I understand, open the terminal"); compose.waitUntil(30_000) { compose.onAllNodesWithText("ATRV").fetchSemanticsNodes().isNotEmpty() }; click("ATRV"); Thread.sleep(1_500); shot("19_terminal")
            compose.onNodeWithContentDescription("Back").performClick()
            click("Settings"); shot("20_settings")
            app.container.session.disconnect()
        }
    }
}
