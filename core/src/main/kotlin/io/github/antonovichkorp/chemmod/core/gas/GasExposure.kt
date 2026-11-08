package io.github.antonovichkorp.chemmod.core.gas

/**
 * Time-integrated exposure model for gas mechanisms.
 *
 * Dose = concentration (ppm) × time (minutes) for chronic, or peak ppm for acute.
 * Effects scale with dose above TLV; IDLH triggers immediate severe effects.
 * Where no mechanism applies, no exposure is computed.
 */
object GasExposure {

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

        val stepMinutes = stepSeconds / 60.0
        val results = mutableListOf<ExposureResult>()
        val updatedDose = mutableMapOf<String, Double>()

        val oxygenFraction = (molesBySpecies["O2"] ?: 0.0) / total

        for (assessment in assessments) {
            if (assessment is GasToxicity.ToxicityAssessment.NoModel) continue
            val m = assessment as GasToxicity.ToxicityAssessment.ByMechanism
            val ppm = m.fraction * 1_000_000.0
            val prevDose = chronicDose[m.species] ?: 0.0
            val newDose = prevDose + ppm * stepMinutes
            updatedDose[m.species] = newDose

            var exceedsChronic = false
            var exceedsAcute = false
            var effectiveTlv = m.tlvPpm
            var effectiveIdlh = m.idlhPpm

            if (m.mechanism == GasToxicity.Mechanism.OXYGEN_DISPLACEMENT) {
                // Oxygen displacement: severity based on how far below 19.5% O2 we are
                // TLV equivalent: 19.5% O2 = safe. Below that, severity increases.
                effectiveTlv = 195_000.0 // 19.5% in ppm of O2
                effectiveIdlh = 100_000.0 // 10% O2 = IDLH for asphyxiation
                val o2Ppm = oxygenFraction * 1_000_000.0
                exceedsChronic = o2Ppm < effectiveTlv // chronic = below safe O2
                exceedsAcute = o2Ppm < effectiveIdlh // acute = IDLH O2 level
            } else {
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
    enum class EffectType { WEAKNESS, WITHER, POISON }

    /** Effect for a mechanism at given severity, or null if none. */
    fun effectType(result: ExposureResult): EffectType? = when {
        result.mechanism == GasToxicity.Mechanism.OXYGEN_DISPLACEMENT && result.severity >= 1 ->
            EffectType.WEAKNESS
        result.mechanism == GasToxicity.Mechanism.CARBON_MONOXIDE_BINDING && result.severity >= 2 ->
            EffectType.WITHER
        result.mechanism == GasToxicity.Mechanism.ACID_WITH_MOISTURE && result.severity >= 2 ->
            EffectType.POISON
        result.mechanism == GasToxicity.Mechanism.OXIDISER && result.severity >= 2 ->
            EffectType.POISON
        else -> null
    }

    /** Amplifier for the effect (0 = level I, 1 = level II, etc.). */
    fun effectAmplifier(result: ExposureResult): Int = when {
        result.mechanism == GasToxicity.Mechanism.OXYGEN_DISPLACEMENT -> 0
        result.mechanism == GasToxicity.Mechanism.CARBON_MONOXIDE_BINDING -> 0
        result.mechanism == GasToxicity.Mechanism.ACID_WITH_MOISTURE -> 0
        result.mechanism == GasToxicity.Mechanism.OXIDISER -> 1
        else -> 0
    }
}