package io.github.antonovichkorp.chemmod.core.radiation

import java.io.InputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Clinical stages of acute radiation syndrome derived from data-defined dose thresholds (6.3). */
enum class RadiationSicknessStage {
    NONE,
    MILD,
    MODERATE,
    SEVERE,
    CRITICAL,
    LETHAL,
}

/**
 * Data-driven dosimetry and radiation-sickness model loaded from `chemmod/radiation/dose_model.json`.
 * External gamma/beta/neutron dose is unaffected by a respirator; inhalation dose (e.g. Rn-220
 * aerosols/progeny) is attenuated when a live gas-mask filter (4.2) is worn.
 */
data class RadiationDoseModel(
    val externalWeightFactor: Double,
    val inhalationWeightFactor: Double,
    val respiratorInhalationProtection: Double,
    val biologicalRecoveryMicrosievertPerSecond: Double,
    val radonDoseFactorMicrosievertPerHourPerMolePerCubicMetre: Double,
    val contaminationDoseFactorMicrosievertPerHourPerKilobecquerel: Double,
    val mildThresholdMicrosievert: Double,
    val moderateThresholdMicrosievert: Double,
    val severeThresholdMicrosievert: Double,
    val criticalThresholdMicrosievert: Double,
    val lethalThresholdMicrosievert: Double,
) {
    init {
        require(externalWeightFactor >= 0.0 && inhalationWeightFactor >= 0.0)
        require(respiratorInhalationProtection in 0.0..1.0)
        require(biologicalRecoveryMicrosievertPerSecond >= 0.0)
        require(mildThresholdMicrosievert < moderateThresholdMicrosievert)
        require(moderateThresholdMicrosievert < severeThresholdMicrosievert)
        require(severeThresholdMicrosievert < criticalThresholdMicrosievert)
        require(criticalThresholdMicrosievert < lethalThresholdMicrosievert)
    }

    /** Computes effective dose increment (µSv) over [elapsedSeconds]. */
    fun doseIncrementMicrosievert(
        externalDoseRateMicrosievertPerHour: Double,
        inhalationDoseRateMicrosievertPerHour: Double,
        elapsedSeconds: Double,
        hasLiveRespiratorFilter: Boolean,
    ): Double {
        require(externalDoseRateMicrosievertPerHour >= 0.0 && externalDoseRateMicrosievertPerHour.isFinite())
        require(inhalationDoseRateMicrosievertPerHour >= 0.0 && inhalationDoseRateMicrosievertPerHour.isFinite())
        require(elapsedSeconds >= 0.0 && elapsedSeconds.isFinite())
        val inhalationTransmission = if (hasLiveRespiratorFilter) {
            1.0 - respiratorInhalationProtection
        } else {
            1.0
        }
        val effectiveRate = externalDoseRateMicrosievertPerHour * externalWeightFactor +
            inhalationDoseRateMicrosievertPerHour * inhalationWeightFactor * inhalationTransmission
        return RadiationExposure.accumulatedDoseMicrosievert(effectiveRate, elapsedSeconds)
    }

    /** Classifies accumulated dose (µSv) into a radiation sickness stage using data thresholds. */
    fun stageForDose(accumulatedMicrosievert: Double): RadiationSicknessStage = when {
        accumulatedMicrosievert >= lethalThresholdMicrosievert -> RadiationSicknessStage.LETHAL
        accumulatedMicrosievert >= criticalThresholdMicrosievert -> RadiationSicknessStage.CRITICAL
        accumulatedMicrosievert >= severeThresholdMicrosievert -> RadiationSicknessStage.SEVERE
        accumulatedMicrosievert >= moderateThresholdMicrosievert -> RadiationSicknessStage.MODERATE
        accumulatedMicrosievert >= mildThresholdMicrosievert -> RadiationSicknessStage.MILD
        else -> RadiationSicknessStage.NONE
    }

    companion object {
        const val CURRENT_SCHEMA = 1
        private val JSON = Json { ignoreUnknownKeys = false; isLenient = false }

        @Volatile
        private var cached: RadiationDoseModel? = null

        fun fromJson(input: InputStream): RadiationDoseModel {
            val text = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val doc = JSON.decodeFromString(DoseModelDocument.serializer(), text)
            require(doc.schemaVersion == CURRENT_SCHEMA) {
                "Unsupported dose model schema: ${doc.schemaVersion}"
            }
            fun threshold(key: String): Double =
                requireNotNull(doc.thresholdsMicrosievert[key]) { "Missing threshold '$key' in dose_model.json" }
            return RadiationDoseModel(
                externalWeightFactor = doc.externalWeightFactor,
                inhalationWeightFactor = doc.inhalationWeightFactor,
                respiratorInhalationProtection = doc.respiratorInhalationProtection,
                biologicalRecoveryMicrosievertPerSecond = doc.biologicalRecoveryMicrosievertPerSecond,
                radonDoseFactorMicrosievertPerHourPerMolePerCubicMetre =
                    doc.radonDoseFactorMicrosievertPerHourPerMolePerCubicMetre,
                contaminationDoseFactorMicrosievertPerHourPerKilobecquerel =
                    doc.contaminationDoseFactorMicrosievertPerHourPerKilobecquerel,
                mildThresholdMicrosievert = threshold("MILD"),
                moderateThresholdMicrosievert = threshold("MODERATE"),
                severeThresholdMicrosievert = threshold("SEVERE"),
                criticalThresholdMicrosievert = threshold("CRITICAL"),
                lethalThresholdMicrosievert = threshold("LETHAL"),
            )
        }

        @JvmStatic
        fun bundled(): RadiationDoseModel = cached ?: synchronized(this) {
            cached ?: run {
                val stream = RadiationDoseModel::class.java
                    .getResourceAsStream("/chemmod/radiation/dose_model.json")
                    ?: error("Bundled dose_model.json is missing")
                stream.use(::fromJson).also { cached = it }
            }
        }
    }
}

@Serializable
private data class DoseModelDocument(
    val schemaVersion: Int,
    val externalWeightFactor: Double,
    val inhalationWeightFactor: Double,
    val respiratorInhalationProtection: Double,
    val biologicalRecoveryMicrosievertPerSecond: Double,
    val radonDoseFactorMicrosievertPerHourPerMolePerCubicMetre: Double,
    val contaminationDoseFactorMicrosievertPerHourPerKilobecquerel: Double,
    val thresholdsMicrosievert: Map<String, Double>,
)
