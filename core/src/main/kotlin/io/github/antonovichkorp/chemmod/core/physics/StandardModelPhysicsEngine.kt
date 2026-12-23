package io.github.antonovichkorp.chemmod.core.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln

enum class ParticleSector {
    QUARK,
    LEPTON,
    GAUGE_BOSON,
    SCALAR_HIGGS,
}

enum class ColorCharge {
    RED,
    GREEN,
    BLUE,
    ANTI_RED,
    ANTI_GREEN,
    ANTI_BLUE,
    COLORLESS,
}

/**
 * One of the 17 fundamental quantum fields of the Standard Model of Particle Physics
 * (6 quarks, 6 leptons, 4 gauge bosons, 1 scalar Higgs boson).
 */
data class ElementaryParticle(
    val symbol: String,
    val name: String,
    val sector: ParticleSector,
    val generation: Int, // 1, 2, 3 for fermions; 0 for bosons
    /** Rest mass in MeV/c^2 (MS-bar / pole mass). */
    val massMeV: Double,
    /** Electric charge in units of elementary charge e (+2/3, -1/3, -1, 0, +1). */
    val electricChargeE: Double,
    /** Spin angular momentum in units of hbar (0.5, 1.0, 0.0). */
    val spinHbar: Double,
    /** Baryon number (+1/3 for quarks, 0 otherwise). */
    val baryonNumber: Double,
    /** Lepton number (+1 for leptons, 0 otherwise). */
    val leptonNumber: Double,
    /** True if the field carries SU(3)_c strong color charge (quarks & gluons). */
    val carriesColorCharge: Boolean,
)

data class HadronCheckResult(
    val isColorSingletAllowed: Boolean,
    val hadronClass: String,
    val totalElectricChargeE: Double,
    val totalBaryonNumber: Double,
    val constituentQuarkMassSumMeV: Double,
    val estimatedQcdBindingMassMeV: Double,
    val freeQuarkForbiddenByConfinement: Boolean,
)

data class ColliderThresholdResult(
    val centerOfMassEnergyGeV: Double,
    val thresholdMassGeV: Double,
    val kinematicallyAllowed: Boolean,
    val electricChargeConserved: Boolean,
    val baryonNumberConserved: Boolean,
    val leptonNumberConserved: Boolean,
    val reactionAllowed: Boolean,
    val strongCouplingAlphaS: Double,
)

/**
 * First-principles Standard Model of Particle Physics & Quantum Chromodynamics (QCD) engine.
 *
 * Defines ONLY the 17 fundamental fields of Nature (6 quarks: u, d, c, s, t, b; 6 leptons;
 * 4 gauge bosons: photon, gluon, W, Z; and the Higgs boson) — ZERO hadron lookup tables!
 * Hadron existence (baryons qqq, mesons q-qbar), electric charge, baryon/lepton conservation,
 * QCD color confinement, asymptotic freedom running coupling alpha_s(Q^2), and collider
 * pair-production thresholds emerge strictly from SU(3)_c x SU(2)_L x U(1)_Y rules.
 */
object StandardModelPhysicsEngine {

    // ---- 6 Quarks (3 generations, fractional charges +2/3 and -1/3, B = +1/3, SU(3)_c color) ----
    val UP = ElementaryParticle("u", "Up quark", ParticleSector.QUARK, 1, 2.16, 2.0 / 3.0, 0.5, 1.0 / 3.0, 0.0, true)
    val DOWN = ElementaryParticle("d", "Down quark", ParticleSector.QUARK, 1, 4.67, -1.0 / 3.0, 0.5, 1.0 / 3.0, 0.0, true)
    val CHARM = ElementaryParticle("c", "Charm quark", ParticleSector.QUARK, 2, 1_270.0, 2.0 / 3.0, 0.5, 1.0 / 3.0, 0.0, true)
    val STRANGE = ElementaryParticle("s", "Strange quark", ParticleSector.QUARK, 2, 93.4, -1.0 / 3.0, 0.5, 1.0 / 3.0, 0.0, true)
    val TOP = ElementaryParticle("t", "Top quark", ParticleSector.QUARK, 3, 172_690.0, 2.0 / 3.0, 0.5, 1.0 / 3.0, 0.0, true)
    val BOTTOM = ElementaryParticle("b", "Bottom quark", ParticleSector.QUARK, 3, 4_180.0, -1.0 / 3.0, 0.5, 1.0 / 3.0, 0.0, true)

    // ---- 6 Leptons (3 generations, L = +1, colorless) ----
    val ELECTRON = ElementaryParticle("e-", "Electron", ParticleSector.LEPTON, 1, 0.51099895, -1.0, 0.5, 0.0, 1.0, false)
    val ELECTRON_NEUTRINO = ElementaryParticle("nu_e", "Electron neutrino", ParticleSector.LEPTON, 1, 1.0e-7, 0.0, 0.5, 0.0, 1.0, false)
    val MUON = ElementaryParticle("mu-", "Muon", ParticleSector.LEPTON, 2, 105.6583755, -1.0, 0.5, 0.0, 1.0, false)
    val MUON_NEUTRINO = ElementaryParticle("nu_mu", "Muon neutrino", ParticleSector.LEPTON, 2, 1.0e-7, 0.0, 0.5, 0.0, 1.0, false)
    val TAU = ElementaryParticle("tau-", "Tau lepton", ParticleSector.LEPTON, 3, 1_776.86, -1.0, 0.5, 0.0, 1.0, false)
    val TAU_NEUTRINO = ElementaryParticle("nu_tau", "Tau neutrino", ParticleSector.LEPTON, 3, 1.0e-7, 0.0, 0.5, 0.0, 1.0, false)

    // ---- 4 Gauge Bosons + Scalar Higgs ----
    val PHOTON = ElementaryParticle("gamma", "Photon", ParticleSector.GAUGE_BOSON, 0, 0.0, 0.0, 1.0, 0.0, 0.0, false)
    val GLUON = ElementaryParticle("g", "Gluon", ParticleSector.GAUGE_BOSON, 0, 0.0, 0.0, 1.0, 0.0, 0.0, true)
    val W_BOSON = ElementaryParticle("W+-", "W boson", ParticleSector.GAUGE_BOSON, 0, 80_377.0, 1.0, 1.0, 0.0, 0.0, false)
    val Z_BOSON = ElementaryParticle("Z0", "Z boson", ParticleSector.GAUGE_BOSON, 0, 91_187.6, 0.0, 1.0, 0.0, 0.0, false)
    val HIGGS = ElementaryParticle("H0", "Higgs boson", ParticleSector.SCALAR_HIGGS, 0, 125_250.0, 0.0, 0.0, 0.0, 0.0, false)

    @JvmStatic
    fun allSixQuarks(): List<ElementaryParticle> = listOf(UP, DOWN, CHARM, STRANGE, TOP, BOTTOM)

    @JvmStatic
    fun allFundamentalFields(): List<ElementaryParticle> = listOf(
        UP, DOWN, CHARM, STRANGE, TOP, BOTTOM,
        ELECTRON, ELECTRON_NEUTRINO, MUON, MUON_NEUTRINO, TAU, TAU_NEUTRINO,
        PHOTON, GLUON, W_BOSON, Z_BOSON, HIGGS,
    )

    /**
     * 1-loop QCD asymptotic freedom running strong coupling constant:
     *   alpha_s(Q) = 12 * pi / ((33 - 2 * n_f) * ln(Q^2 / Lambda_QCD^2))
     * At low Q (~Lambda_QCD ≈ 0.217 GeV), alpha_s diverges -> confinement!
     * At high Q (e.g. M_Z = 91.2 GeV), alpha_s ≈ 0.118 -> asymptotic freedom!
     */
    @JvmStatic
    @JvmOverloads
    fun qcdRunningStrongCoupling(momentumTransferGeV: Double, lambdaQcdGeV: Double = 0.217): Double {
        val q = momentumTransferGeV.coerceAtLeast(lambdaQcdGeV * 1.15)
        val nf = when {
            q >= 173.0 -> 6
            q >= 4.18 -> 5
            q >= 1.27 -> 4
            else -> 3
        }
        val denom = (33.0 - 2.0 * nf) * ln((q * q) / (lambdaQcdGeV * lambdaQcdGeV))
        return ((12.0 * PI) / denom.coerceAtLeast(1.0e-3)).coerceIn(0.05, 5.0)
    }

    /**
     * Evaluates whether a multiquark combination (quarks + antiquarks) forms a color-neutral (SU(3)_c singlet)
     * hadron allowed in free space by QCD confinement:
     * - Single quark / diquark -> FORBIDDEN (color confinement!)
     * - 3 quarks (RGB singlet) -> BARYON (e.g. uud -> proton Q=+1, udd -> neutron Q=0; ~99% of nucleon mass
     *   comes from QCD gluon binding energy ~930 MeV, not the bare u/d Higgs masses!)
     * - 1 quark + 1 antiquark (c + anti-c) -> MESON (e.g. u + dbar -> pi+ Q=+1).
     */
    @JvmStatic
    fun evaluateHadronCombination(
        quarks: List<ElementaryParticle>,
        antiquarks: List<ElementaryParticle> = emptyList(),
    ): HadronCheckResult {
        require(quarks.all { it.sector == ParticleSector.QUARK } && antiquarks.all { it.sector == ParticleSector.QUARK }) {
            "Only quarks/antiquarks participate in hadron assembly"
        }
        val nq = quarks.size
        val na = antiquarks.size
        val netColorMod3 = ((nq - na) % 3 + 3) % 3
        val colorSinglet = (nq + na) >= 2 && netColorMod3 == 0

        val hadronClass = when {
            !colorSinglet -> "COLORED_STATE_CONFINED_FORBIDDEN"
            nq == 3 && na == 0 -> "BARYON"
            nq == 0 && na == 3 -> "ANTIBARYON"
            nq == 1 && na == 1 -> "MESON"
            nq == 2 && na == 2 -> "TETRAQUARK"
            nq == 4 && na == 1 -> "PENTAQUARK"
            else -> "EXOTIC_COLOR_SINGLET"
        }

        val totalQ = quarks.sumOf { it.electricChargeE } - antiquarks.sumOf { it.electricChargeE }
        val totalB = quarks.sumOf { it.baryonNumber } - antiquarks.sumOf { it.baryonNumber }
        val bareMassMeV = quarks.sumOf { it.massMeV } + antiquarks.sumOf { it.massMeV }
        // QCD gluon field energy supplies ~310 MeV per valence quark for light hadrons (chiral symmetry breaking!)
        val bindingMeV = if (colorSinglet) {
            val lightCount = quarks.count { it.massMeV < 200.0 } + antiquarks.count { it.massMeV < 200.0 }
            val perQuark = if (nq == 1 && na == 1) 70.0 else 310.0 // Pions are pseudo-Goldstone bosons (lighter!)
            bareMassMeV + lightCount * perQuark
        } else {
            Double.POSITIVE_INFINITY
        }

        return HadronCheckResult(
            isColorSingletAllowed = colorSinglet,
            hadronClass = hadronClass,
            totalElectricChargeE = totalQ,
            totalBaryonNumber = totalB,
            constituentQuarkMassSumMeV = bareMassMeV,
            estimatedQcdBindingMassMeV = bindingMeV,
            freeQuarkForbiddenByConfinement = !colorSinglet,
        )
    }

    /**
     * Checks whether a collider interaction (initial -> final particles at center-of-mass energy sqrt(s))
     * satisfies energy threshold and exact conservation of electric charge Q, baryon number B, and lepton number L.
     */
    @JvmStatic
    fun evaluateColliderInteraction(
        centerOfMassEnergyGeV: Double,
        initialQ: Double,
        initialB: Double,
        initialL: Double,
        finalParticles: List<ElementaryParticle>,
        finalAntiparticles: List<ElementaryParticle> = emptyList(),
    ): ColliderThresholdResult {
        val thresholdGeV = (finalParticles.sumOf { it.massMeV } + finalAntiparticles.sumOf { it.massMeV }) / 1_000.0
        val finalQ = finalParticles.sumOf { it.electricChargeE } - finalAntiparticles.sumOf { it.electricChargeE }
        val finalB = finalParticles.sumOf { it.baryonNumber } - finalAntiparticles.sumOf { it.baryonNumber }
        val finalL = finalParticles.sumOf { it.leptonNumber } - finalAntiparticles.sumOf { it.leptonNumber }

        val qOk = abs(finalQ - initialQ) < 1.0e-6
        val bOk = abs(finalB - initialB) < 1.0e-6
        val lOk = abs(finalL - initialL) < 1.0e-6
        val eOk = centerOfMassEnergyGeV >= thresholdGeV
        val alphaS = qcdRunningStrongCoupling(centerOfMassEnergyGeV.coerceAtLeast(0.3))

        return ColliderThresholdResult(
            centerOfMassEnergyGeV = centerOfMassEnergyGeV,
            thresholdMassGeV = thresholdGeV,
            kinematicallyAllowed = eOk,
            electricChargeConserved = qOk,
            baryonNumberConserved = bOk,
            leptonNumberConserved = lOk,
            reactionAllowed = eOk && qOk && bOk && lOk,
            strongCouplingAlphaS = alphaS,
        )
    }

    /**
     * Yang–Mills Gauge Theory, Mass Gap, Wilson Loop, Cornell String Breaking & Quark-Gluon Plasma (QGP):
     * - Abelian U(1) (nColors = 1, QED): 1 massless photon, no self-interaction, zero mass gap,
     *   perimeter-law Wilson loop (long-range 1/r Coulomb potential).
     * - Non-Abelian SU(N_c) (nColors = 3, QCD): N_c^2 - 1 = 8 self-interacting gluons ->
     *   non-zero Yang-Mills mass gap (lightest 0++ glueball ~ 1.65 GeV), Cornell flux-tube
     *   potential V(r) = -(4/3)*alpha_s*hbar*c/r + sigma*r (sigma ~ 0.90 GeV/fm), Wilson loop
     *   area law (confinement), string breaking into a new q-qbar pair at r > ~1.3 fm,
     *   and deconfinement into Quark-Gluon Plasma (QGP) above T_c ~ 155 MeV (~1.8e12 K)!
     */
    data class YangMillsGaugeResult(
        val gaugeGroupName: String,
        val gaugeBosonCount: Int,
        val isNonAbelianSelfInteracting: Boolean,
        val massGapGlueballGeV: Double,
        val effectiveStringTensionGeVPerFm: Double,
        val cornellPotentialGeV: Double,
        val stringBreaksIntoJet: Boolean,
        val wilsonLoopLaw: String,
        val isQuarkGluonPlasma: Boolean,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateYangMillsAndQgp(
        nColors: Int = 3,
        quarkSeparationFm: Double = 0.8,
        temperatureMeV: Double = 0.0,
        lambdaQcdGeV: Double = 0.217,
    ): YangMillsGaugeResult {
        val nc = nColors.coerceAtLeast(1)
        val rFm = quarkSeparationFm.coerceAtLeast(0.01)
        val tMeV = temperatureMeV.coerceAtLeast(0.0)
        val hbarCGeVFm = 0.19732698

        if (nc == 1) {
            // Abelian U(1) QED: 1 photon, zero self-interaction, zero mass gap, 1/r Coulomb potential
            val vCoulomb = -(1.0 / 137.036) * hbarCGeVFm / rFm
            return YangMillsGaugeResult(
                gaugeGroupName = "U(1)_EM",
                gaugeBosonCount = 1,
                isNonAbelianSelfInteracting = false,
                massGapGlueballGeV = 0.0,
                effectiveStringTensionGeVPerFm = 0.0,
                cornellPotentialGeV = vCoulomb,
                stringBreaksIntoJet = false,
                wilsonLoopLaw = "PERIMETER_LAW_DECONFINED",
                isQuarkGluonPlasma = false,
            )
        }

        val bosonCount = nc * nc - 1 // 8 gluons for SU(3)_c
        val tcMeV = 155.0 // Lattice QCD crossover temperature (~1.8e12 K)
        val isQgp = tMeV >= tcMeV
        // String tension vanishes smoothly as T -> T_c (deconfinement transition to QGP)
        val sigma0 = 0.90 * (nc / 3.0) // ~0.90 GeV/fm for SU(3)
        val sigmaT = if (isQgp) 0.0 else sigma0 * kotlin.math.sqrt(1.0 - (tMeV / tcMeV) * (tMeV / tcMeV))
        // Lattice pure Yang-Mills 0++ glueball mass gap ~ 7.5 * Lambda_QCD (~1.63 GeV for SU(3))
        val massGap = if (isQgp) 0.0 else 7.5 * lambdaQcdGeV * (nc / 3.0)
        val casimirCf = (nc * nc - 1.0) / (2.0 * nc) // 4/3 for SU(3)
        val qGeV = (hbarCGeVFm / rFm).coerceAtLeast(0.4)
        val alphaS = qcdRunningStrongCoupling(qGeV, lambdaQcdGeV)
        val vCornell = -casimirCf * alphaS * hbarCGeVFm / rFm + sigmaT * rFm
        // String breaks when stored flux-tube energy sigma * r >= ~1.2 GeV (creates new light q-qbar pair -> jet!)
        val stringBreaks = !isQgp && (sigmaT * rFm >= 1.2)
        return YangMillsGaugeResult(
            gaugeGroupName = "SU($nc)_YM",
            gaugeBosonCount = bosonCount,
            isNonAbelianSelfInteracting = true,
            massGapGlueballGeV = massGap,
            effectiveStringTensionGeVPerFm = sigmaT,
            cornellPotentialGeV = vCornell,
            stringBreaksIntoJet = stringBreaks,
            wilsonLoopLaw = if (isQgp) "PERIMETER_LAW_DECONFINED_QGP" else "AREA_LAW_CONFINED",
            isQuarkGluonPlasma = isQgp,
        )
    }

    /**
     * Electroweak Spontaneous Symmetry Breaking (Higgs mechanism: SU(2)_L x U(1)_Y -> U(1)_EM):
     * Derives W+-, Z0, and photon masses strictly from Higgs VEV v (~246.22 GeV) and gauge couplings (g, g').
     */
    data class ElectroweakHiggsResult(
        val higgsVevGeV: Double,
        val wBosonMassGeV: Double,
        val zBosonMassGeV: Double,
        val photonMassGeV: Double,
        val sin2ThetaWeinberg: Double,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateElectroweakHiggsBreaking(
        higgsVevGeV: Double = 246.22,
        su2CouplingG: Double = 0.6528,
        u1HyperchargeCouplingGPrime: Double = 0.3497,
    ): ElectroweakHiggsResult {
        val v = higgsVevGeV.coerceAtLeast(0.0)
        val g = su2CouplingG.coerceAtLeast(1.0e-6)
        val gp = u1HyperchargeCouplingGPrime.coerceAtLeast(1.0e-6)
        val mW = 0.5 * g * v
        val mZ = 0.5 * kotlin.math.sqrt(g * g + gp * gp) * v
        val sin2ThetaW = (gp * gp) / (g * g + gp * gp)
        return ElectroweakHiggsResult(
            higgsVevGeV = v,
            wBosonMassGeV = mW,
            zBosonMassGeV = mZ,
            photonMassGeV = 0.0, // Unbroken U(1)_EM leaves the photon strictly massless!
            sin2ThetaWeinberg = sin2ThetaW,
        )
    }
}
