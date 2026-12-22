package app.obdscanner.domain.fuel

/**
 * Estimates instantaneous fuel flow from live OBD data.
 *
 * Methods, in order of preference:
 * 1. [FuelMethod.FUEL_RATE_PID] — PID 0x5E "engine fuel rate" (L/h) reported by the ECU itself. Rare on gasoline cars.
 * 2. [FuelMethod.MAF] — mass air flow (PID 0x10):
 *       fuel g/s = MAF g/s / (AFR_stoich × λ_commanded) × (1 + (STFT + LTFT)/100)
 *    The trim term adds the fuel the ECU adds/removes on top of its MAF-based base calculation.
 *    During deceleration fuel cut (PID 0x03 = 4, "open loop due to deceleration") fuel is zero.
 * 3. [FuelMethod.SPEED_DENSITY] — no MAF sensor; air mass from the ideal gas law:
 *       air g/s = (RPM / 120) × VE × displacement(L) × MAP(kPa) × 28.97 / (8.314 × IAT(K))
 *    VE (volumetric efficiency) is an assumption (default 0.85); the error can easily be ±15 % until the
 *    calibration factor is tuned against fill-ups.
 *
 * Limits (also documented in README): none of these is exact. Sensor tolerance, E10 blends, VE assumptions
 * and polling gaps all add error. Every number is multiplied by the per-vehicle calibration factor, which
 * the fill-up log suggests. Until the user has calibrated, the UI labels figures as estimates.
 */
enum class FuelMethod { FUEL_RATE_PID, MAF, SPEED_DENSITY, NONE }

data class EngineInputs(
    val rpm: Double?,
    val speedKmh: Double?,
    val mafGs: Double? = null,
    val mapKpa: Double? = null,
    val intakeTempC: Double? = null,
    val fuelRateLph: Double? = null,
    val stftPct: Double? = null,
    val ltftPct: Double? = null,
    /** PID 0x03 byte A: 1 open loop cold, 2 closed loop, 4 open loop decel, 8 open loop fault, 16 closed loop fault. */
    val fuelSystemStatus: Int? = null,
    val commandedLambda: Double? = null,
)

data class FuelSpec(
    val fuelType: FuelType = FuelType.GASOLINE,
    val displacementL: Double = 2.0,
    val volumetricEfficiency: Double = 0.85,
    /** Multiplier tuned from fill-ups. 1.0 = uncalibrated. */
    val calibrationFactor: Double = 1.0,
)

data class FuelRate(val litersPerHour: Double, val method: FuelMethod)

class FuelRateEstimator(private val spec: FuelSpec) {

    fun estimate(i: EngineInputs): FuelRate {
        val rpm = i.rpm ?: return FuelRate(0.0, FuelMethod.NONE)
        if (rpm < 200) return FuelRate(0.0, methodFor(i)) // engine not running
        i.fuelRateLph?.let { return FuelRate(it * spec.calibrationFactor, FuelMethod.FUEL_RATE_PID) }
        if (!spec.fuelType.mafMethodValid) return FuelRate(0.0, FuelMethod.NONE)
        if (i.fuelSystemStatus == 4) return FuelRate(0.0, methodFor(i)) // deceleration fuel cut
        val airGs: Double
        val method: FuelMethod
        when {
            i.mafGs != null -> { airGs = i.mafGs; method = FuelMethod.MAF }
            i.mapKpa != null && i.intakeTempC != null -> {
                airGs = speedDensityAirGs(rpm, i.mapKpa, i.intakeTempC, spec.displacementL, spec.volumetricEfficiency)
                method = FuelMethod.SPEED_DENSITY
            }
            else -> return FuelRate(0.0, FuelMethod.NONE)
        }
        val lambda = i.commandedLambda?.takeIf { it in 0.6..1.5 } ?: 1.0
        val trim = (((i.stftPct ?: 0.0) + (i.ltftPct ?: 0.0)) / 100.0).coerceIn(-0.25, 0.25)
        val fuelGs = airGs / (spec.fuelType.stoichAfr * lambda) * (1 + trim)
        val lph = fuelGs * 3600.0 / spec.fuelType.densityGPerL
        return FuelRate(lph * spec.calibrationFactor, method)
    }

    private fun methodFor(i: EngineInputs) = when {
        i.fuelRateLph != null -> FuelMethod.FUEL_RATE_PID
        i.mafGs != null -> FuelMethod.MAF
        i.mapKpa != null -> FuelMethod.SPEED_DENSITY
        else -> FuelMethod.NONE
    }

    companion object {
        const val AIR_MOLAR_MASS = 28.97
        const val R = 8.314

        fun speedDensityAirGs(rpm: Double, mapKpa: Double, iatC: Double, displacementL: Double, ve: Double): Double =
            (rpm / 120.0) * ve * displacementL * mapKpa * AIR_MOLAR_MASS / (R * (iatC + 273.15))
    }
}
