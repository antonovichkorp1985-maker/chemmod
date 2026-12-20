package io.github.antonovichkorp.chemmod.core.gas

import io.github.antonovichkorp.chemmod.core.Molecule

/**
 * Time-integrated exposure model for gas mechanisms, including delayed pulmonary edema
 * progression modulated by physical exertion (plan 4.1).
 *
 * Dose = concentration (ppm) × time (minutes) for chronic, or peak ppm for acute.
 * Effects scale with dose above TLV; IDLH triggers immediate severe effects.
 * Where no mechanism applies, no exposure is computed.
 */
object GasExposure {

    /** Physical exertion level driving alveolar capillary pressure in delayed pulmonary edema. */
    enum class ExertionLevel(val latencyAcceleration: Double, val hemoptysisDamageMultiplier: Double) {
        RESTING(1.0, 1.0),
        WALKING(1.5, 1.4),
        SPRINTING_OR_HEAVY_LOAD(3.5, 2.5),
    }

    /**
     * Latent pulmonary edema tracker for lipophilic alveolar destructors (phosgene, NO2,
     * perfluoroalkenes). A latent window of 2–12 game minutes elapses after inhaling a triggering
     * dose; physical activity (sprinting, jumping, heavy load) sharply accelerates capillary
     * rupture and hemoptysis onset.
     */
    data class PulmonaryEdemaState(
        val inhaledDosePpmMin: Double = 0.0,
        val effectiveElapsedSeconds: Double = 0.0,
        val latentDurationSeconds: Double = 720.0,
        val hemoptysisActive: Boolean = false,
        val activeEdemaSeconds: Double = 0.0,
    ) {
        companion object {
            /** Minimum inhaled dose (ppm·min) required to initiate latent pulmonary edema. */
            const val TRIGGER_DOSE_PPM_MIN = 0.5
            /** Shortest latent period (2 minutes) for heavy acute exposure. */
            const val MIN_LATENT_SECONDS = 120.0
            /** Longest latent period (12 minutes) for threshold exposure. */
            const val MAX_LATENT_SECONDS = 720.0
            /** Recovery duration after edema onset if the victim survives. */
            const val ACTIVE_EDEMA_DURATION_SECONDS = 300.0
        }

        val isTriggered: Boolean get() = inhaledDosePpmMin >= TRIGGER_DOSE_PPM_MIN

        /** Record additional pulmonotoxin inhalation and advance the latent/active edema clock. */
        fun advance(
            stepSeconds: Double,
            pulmonotoxinPpm: Double,
            exertion: ExertionLevel = ExertionLevel.RESTING,
        ): PulmonaryEdemaState {
            require(stepSeconds >= 0.0) { "Step seconds must be non-negative" }
            val addedDose = if (pulmonotoxinPpm > 0.0) pulmonotoxinPpm * (stepSeconds / 60.0) else 0.0
            val newDose = inhaledDosePpmMin + addedDose
            if (newDose < TRIGGER_DOSE_PPM_MIN) {
                return copy(inhaledDosePpmMin = newDose)
            }
            // Higher inhaled dose compresses latency from 12 min down toward 2 min.
            val severityFactor = ((newDose - TRIGGER_DOSE_PPM_MIN) / 20.0).coerceIn(0.0, 1.0)
            val computedLatency = MAX_LATENT_SECONDS - severityFactor * (MAX_LATENT_SECONDS - MIN_LATENT_SECONDS)
            val targetLatency = minOf(latentDurationSeconds, computedLatency)

            if (!hemoptysisActive) {
                val newElapsed = effectiveElapsedSeconds + stepSeconds * exertion.latencyAcceleration
                val ruptured = newElapsed >= targetLatency
                return copy(
                    inhaledDosePpmMin = newDose,
                    effectiveElapsedSeconds = newElapsed,
                    latentDurationSeconds = targetLatency,
                    hemoptysisActive = ruptured,
                )
            }

            val newActive = activeEdemaSeconds + stepSeconds
            if (newActive >= ACTIVE_EDEMA_DURATION_SECONDS && pulmonotoxinPpm <= 0.0) {
                return PulmonaryEdemaState()
            }
            return copy(
                inhaledDosePpmMin = newDose,
                latentDurationSeconds = targetLatency,
                activeEdemaSeconds = newActive,
            )
        }

        /** Damage per second during active hemoptysis/edema (0.0 during latent period). */
        fun hemoptysisDamagePerSecond(exertion: ExertionLevel): Double {
            if (!hemoptysisActive) return 0.0
            val base = 0.25 * (1.0 + (inhaledDosePpmMin / 25.0).coerceAtMost(2.0))
            return base * exertion.hemoptysisDamageMultiplier
        }
    }

    /** Result of exposure evaluation for one mechanism. */
    data class ExposureResult(
        val mechanism: GasToxicity.Mechanism,
        val species: String,
        val concentrationPpm: Double,
        val tlvPpm: Double,
        val idlhPpm: Double,
        val chronicDosePpmMin: Double,      // ppm × minutes accumulated
        val acutePeakPpm: Double,           // peak ppm in current step
        val exceedsChronic: Boolean,        // chronic dose > TLV × 480 min (8h)
        val exceedsAcute: Boolean,          // peak > IDLH
    ) {
        /** Severity 0..3: 0=none, 1=chronic only, 2=acute, 3=IDLH. */
        val severity: Int
            get() = when {
                exceedsAcute -> 3
                exceedsChronic -> 2
                acutePeakPpm > tlvPpm -> 1
                else -> 0
            }
    }

    /**
     * Evaluate exposure for all mechanisms in the current atmosphere, given a time step
     * and accumulated chronic dose. Returns per-mechanism results and updated chronic doses.
     */
    fun evaluate(
        molesBySpecies: Map<String, Double>,
        stepSeconds: Double,
        chronicDose: MutableMap<String, Double> = mutableMapOf()
    ): Pair<List<ExposureResult>, Map<String, Double>> {
        val assessments = GasToxicity.assess(molesBySpecies)
        val total = molesBySpecies.values.sum()
        if (total <= 0.0) return Pair(listOf(), chronicDose)
        val oxygenFraction = (molesBySpecies["O2"] ?: 0.0) / total
        return evaluateAssessments(assessments, oxygenFraction, stepSeconds, chronicDose)
    }

    /** Graph-native exposure evaluation over molecular graphs with optional ambient air context. */
    fun evaluateMolecules(
        molesByMolecule: Map<Molecule, Double>,
        stepSeconds: Double,
        chronicDose: MutableMap<String, Double> = mutableMapOf(),
        ambientOxygenFraction: Double? = null,
        ambientWaterFraction: Double? = null,
    ): Pair<List<ExposureResult>, Map<String, Double>> {
        val total = molesByMolecule.values.sum()
        if (total <= 0.0) return Pair(listOf(), chronicDose)
        val assessments = GasToxicity.assessMolecules(molesByMolecule, ambientOxygenFraction, ambientWaterFraction)
        val oxygenFraction = ambientOxygenFraction ?: (molesByMolecule.entries
            .filter { it.key.formula() == "O2" }
            .sumOf { it.value } / total)
        return evaluateAssessments(assessments, oxygenFraction, stepSeconds, chronicDose)
    }

    private fun evaluateAssessments(
        assessments: List<GasToxicity.ToxicityAssessment>,
        oxygenFraction: Double,
        stepSeconds: Double,
        chronicDose: MutableMap<String, Double>,
    ): Pair<List<ExposureResult>, Map<String, Double>> {
        val stepMinutes = stepSeconds / 60.0
        val results = mutableListOf<ExposureResult>()
        val updatedDose = mutableMapOf<String, Double>()

        for (assessment in assessments) {
            if (assessment is GasToxicity.ToxicityAssessment.NoModel) continue
            val m = assessment as GasToxicity.ToxicityAssessment.ByMechanism
            val ppm = m.fraction * 1_000_000.0
            val prevDose = chronicDose[m.species] ?: 0.0
            val newDose = prevDose + ppm * stepMinutes
            updatedDose[m.species] = newDose

            val exceedsChronic: Boolean
            val exceedsAcute: Boolean
            val effectiveTlv: Double
            val effectiveIdlh: Double

            if (m.mechanism == GasToxicity.Mechanism.OXYGEN_DISPLACEMENT) {
                effectiveTlv = 195_000.0 // 19.5% in ppm of O2
                effectiveIdlh = 100_000.0 // 10% O2 = IDLH for asphyxiation
                val o2Ppm = oxygenFraction * 1_000_000.0
                exceedsChronic = o2Ppm < effectiveTlv
                exceedsAcute = o2Ppm < effectiveIdlh
            } else {
                effectiveTlv = m.tlvPpm
                effectiveIdlh = m.idlhPpm
                exceedsChronic = newDose > m.tlvPpm * 480.0 // 8-hour TLV
                exceedsAcute = ppm > m.idlhPpm
            }

            results += ExposureResult(
                mechanism = m.mechanism,
                species = m.species,
                concentrationPpm = ppm,
                tlvPpm = effectiveTlv,
                idlhPpm = effectiveIdlh,
                chronicDosePpmMin = newDose,
                acutePeakPpm = ppm,
                exceedsChronic = exceedsChronic,
                exceedsAcute = exceedsAcute
            )
        }

        return Pair(results, updatedDose)
    }

    /** Damage per second for a given severity. Returns damage (half-hearts per second). */
    fun damagePerSecond(result: ExposureResult): Double = when (result.severity) {
        0 -> 0.0
        1 -> 0.05  // chronic: 0.05 hp/s = 1 hp per 10s
        2 -> 0.2   // acute: 0.2 hp/s = 1 hp per 5s
        3 -> 1.0   // IDLH: 1 hp/s = lethal quickly
        else -> 0.0
    }

    /** Effect type for a mechanism at given severity. Null = no effect. */
    enum class EffectType { WEAKNESS, WITHER, POISON, BLINDNESS_MIOSIS, NAUSEA_TREMOR, MINING_FATIGUE_STAMINA }

    /** Effect for a mechanism at given severity, or null if none. */
    fun effectType(result: ExposureResult): EffectType? = when {
        result.mechanism == GasToxicity.Mechanism.OXYGEN_DISPLACEMENT && result.severity >= 1 ->
            EffectType.WEAKNESS
        result.mechanism == GasToxicity.Mechanism.CARBON_MONOXIDE_BINDING && result.severity >= 2 ->
            EffectType.WITHER
        result.mechanism == GasToxicity.Mechanism.TISSUE_HYPOXIA && result.severity >= 2 ->
            EffectType.WITHER
        result.mechanism == GasToxicity.Mechanism.ACID_WITH_MOISTURE && result.severity >= 2 ->
            EffectType.POISON
        result.mechanism == GasToxicity.Mechanism.WATER_SOLUBLE_IRRITANT && result.severity >= 2 ->
            EffectType.NAUSEA_TREMOR
        result.mechanism == GasToxicity.Mechanism.OXIDISER && result.severity >= 2 ->
            EffectType.POISON
        result.mechanism == GasToxicity.Mechanism.DELAYED_PULMONARY_EDEMA && result.severity >= 2 ->
            EffectType.MINING_FATIGUE_STAMINA
        result.mechanism == GasToxicity.Mechanism.CHOLINESTERASE_INHIBITOR && result.severity >= 1 ->
            EffectType.BLINDNESS_MIOSIS
        else -> null
    }

    /** Amplifier for the effect (0 = level I, 1 = level II, etc.). */
    fun effectAmplifier(result: ExposureResult): Int = when {
        result.mechanism == GasToxicity.Mechanism.OXYGEN_DISPLACEMENT -> 0
        result.mechanism == GasToxicity.Mechanism.CARBON_MONOXIDE_BINDING -> 0
        result.mechanism == GasToxicity.Mechanism.TISSUE_HYPOXIA -> 1
        result.mechanism == GasToxicity.Mechanism.ACID_WITH_MOISTURE -> 0
        result.mechanism == GasToxicity.Mechanism.WATER_SOLUBLE_IRRITANT -> 0
        result.mechanism == GasToxicity.Mechanism.OXIDISER -> 1
        result.mechanism == GasToxicity.Mechanism.DELAYED_PULMONARY_EDEMA -> 1
        result.mechanism == GasToxicity.Mechanism.CHOLINESTERASE_INHIBITOR -> 1
        else -> 0
    }
}