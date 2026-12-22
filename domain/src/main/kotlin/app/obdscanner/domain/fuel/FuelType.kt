package app.obdscanner.domain.fuel

/**
 * Stoichiometric air/fuel ratio and density used by the MAF method.
 * Gasoline AFR 14.7 and ~740 g/L are textbook values (US DOE AFDC fuel properties); US E10 pump fuel is
 * closer to 14.1 which makes an uncalibrated MAF estimate read a few percent low. The per-vehicle
 * calibration factor absorbs this once the user logs fill-ups.
 */
enum class FuelType(val stoichAfr: Double, val densityGPerL: Double, val mafMethodValid: Boolean) {
    GASOLINE(14.7, 740.0, true),
    HYBRID_GASOLINE(14.7, 740.0, true),
    E85(9.8, 785.0, true),
    /** Diesels run lean with a varying ratio: MAF cannot estimate fuel. Only PID 0x5E works. */
    DIESEL(14.5, 832.0, false),
    /** Electric vehicles: no fuel. */
    ELECTRIC(0.0, 0.0, false),
}
