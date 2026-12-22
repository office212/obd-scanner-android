package app.obdscanner.obd.pid

/** How often a PID is worth asking for while driving. */
enum class PollRate(val intervalMs: Long) {
    /** Speed, RPM, airflow, throttle: what the driver feels. Every cycle. */
    FAST(0),
    /** Temperatures, trims, O2: change over seconds. */
    MEDIUM(2_000),
    /** Fuel level, voltages, ambient: change over minutes. */
    SLOW(10_000),
    /** Read once per connection (static or diagnostic). */
    ONCE(Long.MAX_VALUE),
}

/**
 * A SAE J1979 Mode 01 PID with its decoding formula. Formulas follow the public SAE J1979 definitions
 * (as documented e.g. on Wikipedia "OBD-II PIDs"). [bytes] is the number of data bytes after the PID byte.
 */
enum class Pid(
    val code: Int,
    val bytes: Int,
    val unit: String,
    val rate: PollRate,
    val decode: (IntArray) -> Double,
) {
    MONITOR_STATUS(0x01, 4, "", PollRate.ONCE, { 0.0 }),
    FUEL_SYSTEM_STATUS(0x03, 2, "", PollRate.MEDIUM, { it[0].toDouble() }),
    ENGINE_LOAD(0x04, 1, "%", PollRate.FAST, { it[0] * 100.0 / 255 }),
    COOLANT_TEMP(0x05, 1, "°C", PollRate.MEDIUM, { it[0] - 40.0 }),
    STFT_B1(0x06, 1, "%", PollRate.MEDIUM, { trim(it[0]) }),
    LTFT_B1(0x07, 1, "%", PollRate.MEDIUM, { trim(it[0]) }),
    STFT_B2(0x08, 1, "%", PollRate.MEDIUM, { trim(it[0]) }),
    LTFT_B2(0x09, 1, "%", PollRate.MEDIUM, { trim(it[0]) }),
    FUEL_PRESSURE(0x0A, 1, "kPa", PollRate.SLOW, { it[0] * 3.0 }),
    MAP(0x0B, 1, "kPa", PollRate.FAST, { it[0].toDouble() }),
    RPM(0x0C, 2, "rpm", PollRate.FAST, { (it[0] * 256 + it[1]) / 4.0 }),
    SPEED(0x0D, 1, "km/h", PollRate.FAST, { it[0].toDouble() }),
    TIMING_ADVANCE(0x0E, 1, "°", PollRate.MEDIUM, { it[0] / 2.0 - 64 }),
    INTAKE_TEMP(0x0F, 1, "°C", PollRate.MEDIUM, { it[0] - 40.0 }),
    MAF(0x10, 2, "g/s", PollRate.FAST, { (it[0] * 256 + it[1]) / 100.0 }),
    THROTTLE(0x11, 1, "%", PollRate.FAST, { it[0] * 100.0 / 255 }),
    O2_SENSORS_PRESENT(0x13, 1, "", PollRate.ONCE, { it[0].toDouble() }),
    /** Upstream narrowband O2, bank 1 sensor 1. Voltage only (the trim byte is ignored). */
    O2_B1S1(0x14, 2, "V", PollRate.MEDIUM, { it[0] / 200.0 }),
    O2_B1S2(0x15, 2, "V", PollRate.MEDIUM, { it[0] / 200.0 }),
    O2_B2S1(0x18, 2, "V", PollRate.MEDIUM, { it[0] / 200.0 }),
    OBD_STANDARD(0x1C, 1, "", PollRate.ONCE, { it[0].toDouble() }),
    RUN_TIME(0x1F, 2, "s", PollRate.SLOW, { (it[0] * 256 + it[1]).toDouble() }),
    DISTANCE_WITH_MIL(0x21, 2, "km", PollRate.ONCE, { (it[0] * 256 + it[1]).toDouble() }),
    /** Wide-band O2 B1S1, equivalence ratio (lambda). */
    O2_WIDE_B1S1_LAMBDA(0x24, 4, "λ", PollRate.MEDIUM, { (it[0] * 256 + it[1]) * 2.0 / 65536 }),
    COMMANDED_EVAP_PURGE(0x2E, 1, "%", PollRate.SLOW, { it[0] * 100.0 / 255 }),
    FUEL_LEVEL(0x2F, 1, "%", PollRate.SLOW, { it[0] * 100.0 / 255 }),
    WARMUPS_SINCE_CLEAR(0x30, 1, "", PollRate.ONCE, { it[0].toDouble() }),
    DISTANCE_SINCE_CLEAR(0x31, 2, "km", PollRate.ONCE, { (it[0] * 256 + it[1]).toDouble() }),
    BARO(0x33, 1, "kPa", PollRate.SLOW, { it[0].toDouble() }),
    /** Wide-band O2 B1S1 (current type), equivalence ratio. */
    O2_WIDE_B1S1_LAMBDA_CURRENT(0x34, 4, "λ", PollRate.MEDIUM, { (it[0] * 256 + it[1]) * 2.0 / 65536 }),
    CATALYST_TEMP_B1S1(0x3C, 2, "°C", PollRate.SLOW, { (it[0] * 256 + it[1]) / 10.0 - 40 }),
    MONITOR_STATUS_THIS_CYCLE(0x41, 4, "", PollRate.ONCE, { 0.0 }),
    CONTROL_MODULE_VOLTAGE(0x42, 2, "V", PollRate.SLOW, { (it[0] * 256 + it[1]) / 1000.0 }),
    ABSOLUTE_LOAD(0x43, 2, "%", PollRate.MEDIUM, { (it[0] * 256 + it[1]) * 100.0 / 255 }),
    COMMANDED_LAMBDA(0x44, 2, "λ", PollRate.MEDIUM, { (it[0] * 256 + it[1]) * 2.0 / 65536 }),
    RELATIVE_THROTTLE(0x45, 1, "%", PollRate.MEDIUM, { it[0] * 100.0 / 255 }),
    AMBIENT_TEMP(0x46, 1, "°C", PollRate.SLOW, { it[0] - 40.0 }),
    ACCEL_PEDAL_D(0x49, 1, "%", PollRate.FAST, { it[0] * 100.0 / 255 }),
    COMMANDED_THROTTLE(0x4C, 1, "%", PollRate.MEDIUM, { it[0] * 100.0 / 255 }),
    FUEL_TYPE(0x51, 1, "", PollRate.ONCE, { it[0].toDouble() }),
    ETHANOL_PERCENT(0x52, 1, "%", PollRate.ONCE, { it[0] * 100.0 / 255 }),
    OIL_TEMP(0x5C, 1, "°C", PollRate.MEDIUM, { it[0] - 40.0 }),
    ENGINE_FUEL_RATE(0x5E, 2, "L/h", PollRate.FAST, { (it[0] * 256 + it[1]) / 20.0 }),
    ;

    val hex: String get() = "%02X".format(code)

    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Int): Pid? = byCode[code]

        /** "Supported PIDs" bitmap PIDs: 0x00, 0x20, 0x40, ... 0xC0. */
        val SUPPORT_PIDS = listOf(0x00, 0x20, 0x40, 0x60, 0x80, 0xA0, 0xC0)

        private fun trim(a: Int): Double = (a - 128) * 100.0 / 128
    }
}

data class PidValue(val pid: Pid, val value: Double, val raw: IntArray, val timeMs: Long) {
    override fun equals(other: Any?) = other is PidValue && other.pid == pid && other.value == value && other.timeMs == timeMs
    override fun hashCode() = pid.hashCode() * 31 + value.hashCode()
}
