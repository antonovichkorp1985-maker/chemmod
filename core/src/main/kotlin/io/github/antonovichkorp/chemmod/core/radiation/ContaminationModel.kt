package io.github.antonovichkorp.chemmod.core.radiation

/**
 * Decontamination procedures for items, tools, and world surfaces (plan 6.7).
 * Each method specifies how much of the removable and fixed surface activity it strips.
 */
enum class DecontaminationMethod(
    val removableRemovalFraction: Double,
    val fixedRemovalFraction: Double,
) {
    /** Plain water rinse: washes off most loose dust/aerosol, leaves fixed contamination. */
    WATER_RINSE(0.85, 0.05),
    /** Chelating / detergent / acid decon bath: removes almost all loose and most fixed activity. */
    CHELATING_WASH(0.99, 0.90),
    /** Complete mechanical surface stripping / tool disassembly & part swap: full removal. */
    DISASSEMBLY(1.0, 1.0),
}

/**
 * Radioactive surface contamination carried by an item stack or world chunk cell (plan 6.7).
 * Split into removable (loose dust/fallout) and fixed (bound into oxide/pores) activity in Bq.
 */
data class SurfaceContamination @JvmOverloads constructor(
    val nuclideId: String,
    val removableActivityBecquerel: Double,
    val fixedActivityBecquerel: Double = 0.0,
) {
    init {
        require(nuclideId.isNotBlank()) { "Nuclide id must not be blank" }
        require(removableActivityBecquerel >= 0.0 && removableActivityBecquerel.isFinite())
        require(fixedActivityBecquerel >= 0.0 && fixedActivityBecquerel.isFinite())
    }

    val totalActivityBecquerel: Double
        get() = removableActivityBecquerel + fixedActivityBecquerel

    val isClean: Boolean
        get() = totalActivityBecquerel <= CLEAN_THRESHOLD_BQ

    /** Ambient dose rate (µSv/h) emitted by this contaminated item/surface at contact/inventory distance. */
    @JvmOverloads
    fun doseRateMicrosievertPerHour(doseModel: RadiationDoseModel = RadiationDoseModel.bundled()): Double =
        (totalActivityBecquerel / 1_000.0) * doseModel.contaminationDoseFactorMicrosievertPerHourPerKilobecquerel

    /** Applies a [DecontaminationMethod] and returns the residual [SurfaceContamination]. */
    fun decontaminate(method: DecontaminationMethod): SurfaceContamination {
        val nextRemovable = removableActivityBecquerel * (1.0 - method.removableRemovalFraction)
        val nextFixed = fixedActivityBecquerel * (1.0 - method.fixedRemovalFraction)
        return SurfaceContamination(
            nuclideId = nuclideId,
            removableActivityBecquerel = if (nextRemovable <= CLEAN_THRESHOLD_BQ) 0.0 else nextRemovable,
            fixedActivityBecquerel = if (nextFixed <= CLEAN_THRESHOLD_BQ) 0.0 else nextFixed,
        )
    }

    /** Accumulates additional fallout/transfer onto this surface. */
    fun deposit(additionalRemovableBq: Double, additionalFixedBq: Double = 0.0): SurfaceContamination {
        require(additionalRemovableBq >= 0.0 && additionalFixedBq >= 0.0)
        return copy(
            removableActivityBecquerel = removableActivityBecquerel + additionalRemovableBq,
            fixedActivityBecquerel = fixedActivityBecquerel + additionalFixedBq,
        )
    }

    companion object {
        const val CLEAN_THRESHOLD_BQ: Double = 1.0e-3

        @JvmStatic
        fun clean(nuclideId: String = "chemmod:thorium_232"): SurfaceContamination =
            SurfaceContamination(nuclideId, 0.0, 0.0)
    }
}
