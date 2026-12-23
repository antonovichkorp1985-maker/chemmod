package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.Molecule
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/** Simple immutable 3D physical vector (SI units) for electromagnetic field laws. */
data class Vec3d(val x: Double, val y: Double, val z: Double) {
    fun magnitude(): Double = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3d {
        val m = magnitude()
        return if (m > 1.0e-15) Vec3d(x / m, y / m, z / m) else Vec3d(0.0, 0.0, 0.0)
    }
    operator fun plus(other: Vec3d): Vec3d = Vec3d(x + other.x, y + other.y, z + other.z)
    operator fun times(scalar: Double): Vec3d = Vec3d(x * scalar, y * scalar, z * scalar)
    fun dot(other: Vec3d): Double = x * other.x + y * other.y + z * other.z
    fun cross(other: Vec3d): Vec3d = Vec3d(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x,
    )
}

/**
 * First-principles Magnetic & Electromagnetic Field Laws engine (ZERO substance tables):
 *
 *  1. Right-hand screw / Gimlet rule (Правило буравчика, Biot–Savart / Ampère):
 *     `B = (μ_0 * I / (2 π r)) * (I_hat × r_hat)` around a straight current-carrying conductor.
 *  2. Solenoid / Coil magnetic field with core permeability μ_r (ferromagnet Fe/Co/Ni below Curie T_C!):
 *     `B = μ_0 * μ_r * (N * I / L)`.
 *  3. Lorentz Force (Сила Лоренца / правило левой руки для заряда):
 *     `F = q * (E + v × B)` and cyclotron radius `r_c = m * v_perp / (|q| * B)`.
 *  4. Ampère Force (Сила Ампера / правило левой руки для проводника):
 *     `F = I * (L × B)`.
 *  5. Motional EMF (Правило правой руки — генератор):
 *     `ε = (v × B) · L`.
 *  6. Force per unit length between two parallel currents:
 *     `F / L = μ_0 * I_1 * I_2 / (2 π d)` (positive = attractive when parallel, negative = repulsive).
 *  7. Magnetic flux `Φ = B · A` and inductor stored magnetic energy `W_m = 0.5 * L * I^2`.
 */
object MagneticFieldLawsEngine {
    /** Vacuum magnetic permeability μ_0 = 4π × 10^-7 T·m/A. */
    const val MU_0: Double = 4.0 * PI * 1.0e-7

    /**
     * Right-hand screw rule (правило буравчика): magnetic field vector B (Tesla) at displacement
     * vector [radialOffsetMeters] from a straight wire carrying [currentAmps] along [currentDirection].
     */
    @JvmStatic
    fun straightWireMagneticFieldTesla(
        currentAmps: Double,
        currentDirection: Vec3d,
        radialOffsetMeters: Vec3d,
    ): Vec3d {
        val r = radialOffsetMeters.magnitude()
        require(r > 1.0e-12) { "Radial distance must be > 0" }
        val iHat = currentDirection.normalized()
        val rHat = radialOffsetMeters.normalized()
        val bMag = (MU_0 * currentAmps) / (2.0 * PI * r)
        return iHat.cross(rHat) * bMag
    }

    /**
     * Relative magnetic permeability μ_r derived from [ElectromagnetismMaterialEngine] at [temperatureK]:
     * ferromagnets below Curie T_C give high μ_r (~1000), dropping to ~1.0001 above T_C!
     */
    @JvmStatic
    @JvmOverloads
    fun relativePermeability(coreMaterial: Molecule?, temperatureK: Double = 293.15): Double {
        if (coreMaterial == null) return 1.0
        val em = ElectromagnetismMaterialEngine.evaluate(coreMaterial, temperatureK, false)
        return when (em.magneticClass) {
            MagneticClass.FERROMAGNETIC -> {
                val tc = em.curieTemperatureK ?: 1000.0
                val proximity = (1.0 - (temperatureK / tc).coerceIn(0.0, 0.99))
                (1.0 + 1200.0 * proximity).coerceAtLeast(1.0)
            }
            MagneticClass.PARAMAGNETIC -> 1.0002
            MagneticClass.DIAMAGNETIC -> 0.99999
        }
    }

    /** Solenoid magnetic field magnitude inside coil: B = μ_0 * μ_r * (N * I / L) (Tesla). */
    @JvmStatic
    @JvmOverloads
    fun solenoidMagneticFieldTesla(
        turnsN: Int,
        currentAmps: Double,
        lengthMeters: Double,
        coreMaterial: Molecule? = null,
        temperatureK: Double = 293.15,
    ): Double {
        require(turnsN > 0 && lengthMeters > 0.0)
        val muR = relativePermeability(coreMaterial, temperatureK)
        return MU_0 * muR * (turnsN * currentAmps / lengthMeters)
    }

    /** Lorentz force vector F = q * (E + v × B) (Newtons) — left-hand rule for moving charges. */
    @JvmStatic
    fun lorentzForceNewtons(
        chargeCoulombs: Double,
        electricFieldVPerM: Vec3d,
        velocityMPerS: Vec3d,
        magneticFieldTesla: Vec3d,
    ): Vec3d = (electricFieldVPerM + velocityMPerS.cross(magneticFieldTesla)) * chargeCoulombs

    /** Cyclotron gyration radius r_c = m * v_perp / (|q| * B) (meters). */
    @JvmStatic
    fun cyclotronRadiusMeters(
        massKg: Double,
        perpendicularSpeedMPerS: Double,
        chargeCoulombs: Double,
        magneticFieldMagnitudeTesla: Double,
    ): Double {
        require(massKg > 0.0 && abs(chargeCoulombs) > 0.0 && magneticFieldMagnitudeTesla > 0.0)
        return (massKg * abs(perpendicularSpeedMPerS)) / (abs(chargeCoulombs) * magneticFieldMagnitudeTesla)
    }

    /** Ampère force vector F = I * (L × B) (Newtons) — left-hand rule for a current-carrying wire. */
    @JvmStatic
    fun ampereForceNewtons(
        currentAmps: Double,
        wireLengthVectorMeters: Vec3d,
        magneticFieldTesla: Vec3d,
    ): Vec3d = wireLengthVectorMeters.cross(magneticFieldTesla) * currentAmps

    /** Motional EMF ε = (v × B) · L (Volts) — right-hand generator rule! */
    @JvmStatic
    fun motionalEmfVolts(
        velocityMPerS: Vec3d,
        magneticFieldTesla: Vec3d,
        wireLengthVectorMeters: Vec3d,
    ): Double = velocityMPerS.cross(magneticFieldTesla).dot(wireLengthVectorMeters)

    /**
     * Force per meter between two parallel wires carrying I1 and I2 separated by [distanceMeters].
     * Positive = attractive (same direction currents), negative = repulsive (opposite currents).
     */
    @JvmStatic
    fun parallelWiresForcePerMeter(current1Amps: Double, current2Amps: Double, distanceMeters: Double): Double {
        require(distanceMeters > 0.0)
        return (MU_0 * current1Amps * current2Amps) / (2.0 * PI * distanceMeters)
    }

    /** Magnetic flux Φ = B · A (Webers). */
    @JvmStatic
    fun magneticFluxWebers(magneticFieldTesla: Vec3d, areaNormalVectorM2: Vec3d): Double =
        magneticFieldTesla.dot(areaNormalVectorM2)

    /** Magnetic energy stored in an inductor W_m = 0.5 * L * I^2 (Joules). */
    @JvmStatic
    fun magneticEnergyJoules(inductanceHenries: Double, currentAmps: Double): Double {
        require(inductanceHenries >= 0.0)
        return 0.5 * inductanceHenries * currentAmps * currentAmps
    }

    /** Vacuum permittivity ε_0 = 8.8541878128 × 10^-12 F/m and impedance Z_0 = sqrt(μ_0 / ε_0) ≈ 376.73 Ω. */
    const val EPS_0: Double = 8.8541878128e-12
    const val VACUUM_IMPEDANCE_OHMS: Double = 376.730313668

    /**
     * Poynting energy flux vector S = (1 / μ_0) * (E × B) [W/m^2] — exact electromagnetic power flow
     * in free space (for both propagating EM waves and DC circuits!).
     */
    @JvmStatic
    fun poyntingVectorWPerM2(electricFieldVPerM: Vec3d, magneticFieldTesla: Vec3d): Vec3d =
        electricFieldVPerM.cross(magneticFieldTesla) * (1.0 / MU_0)

    /** Electromagnetic field energy density u = 0.5 * (ε_0 * ε_r * E^2 + B^2 / (μ_0 * μ_r)) [J/m^3]. */
    @JvmStatic
    @JvmOverloads
    fun emFieldEnergyDensityJPerM3(
        electricFieldVPerM: Vec3d,
        magneticFieldTesla: Vec3d,
        relativePermittivity: Double = 1.0,
        relativePermeability: Double = 1.0,
    ): Double {
        val e2 = electricFieldVPerM.dot(electricFieldVPerM)
        val b2 = magneticFieldTesla.dot(magneticFieldTesla)
        return 0.5 * (EPS_0 * relativePermittivity.coerceAtLeast(1.0) * e2 +
            b2 / (MU_0 * relativePermeability.coerceAtLeast(1.0e-6)))
    }

    /** Maxwell displacement current density J_d = ε_0 * ε_r * (dE / dt) [A/m^2] (closes Ampère–Maxwell law). */
    @JvmStatic
    @JvmOverloads
    fun maxwellDisplacementCurrentDensityAPerM2(dEdtVPerMSec: Double, relativePermittivity: Double = 1.0): Double =
        EPS_0 * relativePermittivity.coerceAtLeast(1.0) * dEdtVPerMSec

    /** Larmor radiated EM power of a non-relativistic accelerated charge: P = q^2 * a^2 / (6 * pi * ε_0 * c^3) [W]. */
    @JvmStatic
    fun larmorRadiatedPowerWatts(chargeCoulombs: Double, accelerationMPerS2: Double): Double {
        val c = 299_792_458.0
        return (chargeCoulombs * chargeCoulombs * accelerationMPerS2 * accelerationMPerS2) /
            (6.0 * PI * EPS_0 * c * c * c)
    }

    /**
     * Classical Hall Effect transverse voltage V_H = (I * B) / (n * q * t) [Volts]:
     * sign distinguishes n-type (electrons, q = -e) vs p-type (holes, q = +e) carriers and enables
     * solid-state Hall-effect magnetic field sensors!
     */
    @JvmStatic
    fun hallVoltageVolts(
        currentAmps: Double,
        magneticFieldTesla: Double,
        carrierDensityPerM3: Double,
        carrierChargeCoulombs: Double,
        slabThicknessMeters: Double,
    ): Double {
        require(carrierDensityPerM3 > 0.0 && abs(carrierChargeCoulombs) > 0.0 && slabThicknessMeters > 0.0)
        return (currentAmps * magneticFieldTesla) / (carrierDensityPerM3 * carrierChargeCoulombs * slabThicknessMeters)
    }
}
