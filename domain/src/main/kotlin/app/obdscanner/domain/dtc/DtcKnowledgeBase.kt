package app.obdscanner.domain.dtc

import app.obdscanner.obd.dtc.Dtc
import app.obdscanner.obd.dtc.DtcKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

enum class Severity { LOW, MEDIUM, HIGH, CRITICAL, UNKNOWN }
enum class DriveAdvice { SAFE, CAUTION, STOP, UNKNOWN }

/** Where the explanation came from, so the UI can be honest about it. */
enum class DtcSource {
    /** Our own curated plain-language entry (English + Hebrew). */
    CURATED,
    /** Generic SAE code we have no plain-language entry for; title from OBDex (CC0), English only. */
    GENERIC_TITLE_ONLY,
    /** Generic code range we know nothing more about than its subsystem. */
    CATEGORY_ONLY,
    /** Manufacturer-specific code: meaning depends on the make; we do not guess. */
    MANUFACTURER_SPECIFIC,
}

enum class DtcCategory {
    FUEL_AIR_METERING, INJECTOR_CIRCUIT, IGNITION_MISFIRE, AUX_EMISSIONS, SPEED_IDLE_INPUTS,
    COMPUTER_OUTPUTS, TRANSMISSION, HYBRID, NETWORK, BODY, CHASSIS, UNKNOWN,
}

data class DtcText(val title: String, val meaning: String, val causes: List<String>, val advice: String)

data class DtcInfo(
    val code: String,
    val source: DtcSource,
    val category: DtcCategory,
    val severity: Severity,
    val drive: DriveAdvice,
    /** Localized curated text, or null. */
    val text: DtcText?,
    /** English title from OBDex when no curated text exists. */
    val genericTitleEn: String?,
)

/**
 * Bundled, offline DTC knowledge.
 * - generic_dtc.json: our own plain-language texts in English and Hebrew (written for this project).
 * - obdex_titles.json: English titles of all generic SAE codes from OBDex (CC0-1.0), used as a fallback.
 * Manufacturer-specific codes (P1xxx, P30-P33xx, B1/B2, C1/C2, U1/U2) are labelled as such and never guessed.
 */
class DtcKnowledgeBase(curatedJson: String, obdexJson: String?) {

    private data class Entry(val severity: Severity, val drive: DriveAdvice, val texts: Map<String, DtcText>)

    private val curated: Map<String, Entry>
    private val titles: Map<String, String>

    init {
        val json = Json { ignoreUnknownKeys = true }
        val root = json.parseToJsonElement(curatedJson).jsonObject
        curated = root["codes"]!!.jsonObject.mapValues { (_, v) ->
            val o = v.jsonObject
            Entry(
                runCatching { Severity.valueOf(o["severity"]!!.jsonPrimitive.content) }.getOrDefault(Severity.UNKNOWN),
                runCatching { DriveAdvice.valueOf(o["drive"]!!.jsonPrimitive.content) }.getOrDefault(DriveAdvice.UNKNOWN),
                listOf("en", "he").mapNotNull { lang -> (o[lang] as? JsonObject)?.let { lang to text(it) } }.toMap(),
            )
        }
        titles = obdexJson?.let { s ->
            json.parseToJsonElement(s).jsonObject["titles"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
        } ?: emptyMap()
    }

    private fun text(o: JsonObject) = DtcText(
        o["title"]!!.jsonPrimitive.content,
        o["meaning"]!!.jsonPrimitive.content,
        o["causes"]!!.jsonArray.map { it.jsonPrimitive.content },
        o["advice"]!!.jsonPrimitive.content,
    )

    val curatedCount: Int get() = curated.size
    val titleCount: Int get() = titles.size

    /** [language] "he" for Hebrew, anything else falls back to English. */
    fun lookup(code: String, language: String): DtcInfo {
        val c = code.uppercase()
        val category = categoryOf(c)
        val generic = Dtc(c, DtcKind.STORED, "").isGeneric
        curated[c]?.let { e ->
            val t = e.texts[if (language == "he" || language == "iw") "he" else "en"] ?: e.texts["en"]
            return DtcInfo(c, DtcSource.CURATED, category, e.severity, e.drive, t, titles[c])
        }
        if (!generic) return DtcInfo(c, DtcSource.MANUFACTURER_SPECIFIC, category, Severity.UNKNOWN, DriveAdvice.UNKNOWN, null, null)
        titles[c]?.let { return DtcInfo(c, DtcSource.GENERIC_TITLE_ONLY, category, Severity.UNKNOWN, DriveAdvice.UNKNOWN, null, it) }
        return DtcInfo(c, DtcSource.CATEGORY_ONLY, category, Severity.UNKNOWN, DriveAdvice.UNKNOWN, null, null)
    }

    companion object {
        /** Subsystem from the SAE J2012 code structure. */
        fun categoryOf(code: String): DtcCategory {
            if (code.length != 5) return DtcCategory.UNKNOWN
            return when (code[0]) {
                'B' -> DtcCategory.BODY
                'C' -> DtcCategory.CHASSIS
                'U' -> DtcCategory.NETWORK
                'P' -> when (code[2]) {
                    '0', '1' -> DtcCategory.FUEL_AIR_METERING
                    '2' -> if (code[1] == '0') DtcCategory.INJECTOR_CIRCUIT else DtcCategory.FUEL_AIR_METERING
                    '3' -> DtcCategory.IGNITION_MISFIRE
                    '4' -> DtcCategory.AUX_EMISSIONS
                    '5' -> DtcCategory.SPEED_IDLE_INPUTS
                    '6' -> DtcCategory.COMPUTER_OUTPUTS
                    '7', '8', '9' -> DtcCategory.TRANSMISSION
                    'A' -> if (code[1] == '0') DtcCategory.HYBRID else DtcCategory.FUEL_AIR_METERING
                    else -> DtcCategory.UNKNOWN
                }
                else -> DtcCategory.UNKNOWN
            }
        }

        fun loadFromResources(): DtcKnowledgeBase {
            val loader = DtcKnowledgeBase::class.java.classLoader!!
            val curated = loader.getResourceAsStream("dtc/generic_dtc.json")!!.use { it.readBytes().toString(Charsets.UTF_8) }
            val obdex = loader.getResourceAsStream("dtc/obdex_titles.json")?.use { it.readBytes().toString(Charsets.UTF_8) }
            return DtcKnowledgeBase(curated, obdex)
        }
    }
}
