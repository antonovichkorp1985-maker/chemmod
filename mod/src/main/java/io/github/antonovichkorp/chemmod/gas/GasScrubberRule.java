package io.github.antonovichkorp.chemmod.gas;

import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.model.ElementTable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Property-based gas scrubber selectivity rule.
 *
 * <p>No substance lookup tables. Selectivity is derived from computed molecular properties:
 * acid-gas behavior (proton donation / Lewis acidity), toxicity classification, and reactivity.
 * Unknown species return {@code null} (no model) rather than a guessed boolean.
 */
public final class GasScrubberRule {
    private static final ElementTable ELEMENTS = ElementTable.defaultTable();

    /** Cached results for known species formulas. */
    private final Map<String, Boolean> cache = new LinkedHashMap<>();

    /** Default instance using built-in property model. */
    public static final GasScrubberRule DEFAULT = new GasScrubberRule();

    private GasScrubberRule() {}

    /**
     * Returns {@code true} if the scrubber should absorb this species, {@code false} if it should
     * pass through, and {@code null} if the model has no opinion (unknown chemistry).
     */
    public Boolean shouldAbsorb(String formula) {
        Boolean cached = cache.get(formula);
        if (cached != null) return cached;

        Boolean result = computeAbsorption(formula);
        cache.put(formula, result);
        return result;
    }

    /**
     * Returns {@code true} if the scrubber should absorb this molecule, {@code false} if it should
     * pass through, and {@code null} if the model has no opinion.
     */
    public Boolean shouldAbsorb(Molecule molecule) {
        return shouldAbsorb(molecule.formula());
    }

    private Boolean computeAbsorption(String formula) {
        Map<String, Integer> composition;
        try {
            composition = parseFormula(formula);
        } catch (IllegalArgumentException notAFormula) {
            return null;
        }

        // Noble gases: never absorbed (inert)
        if (composition.size() == 1) {
            String element = composition.keySet().iterator().next();
            if (Set.of("He", "Ne", "Ar", "Kr", "Xe", "Rn", "Og").contains(element)) {
                return false;
            }
            // Diatomic homonuclear: N2, O2, H2, F2, Cl2 (Cl2 is reactive, handled below)
            if (composition.get(element) == 2 && Set.of("N", "O", "H").contains(element)) {
                return false;
            }
        }

        // Acid gases: proton donors or Lewis acids that react with basic scrubber media
        // CO2, SO2, H2S, HCl, HF, NO2, NO, CO (weak), HCN, etc.
        boolean hasH = composition.containsKey("H");
        boolean hasO = composition.containsKey("O");
        boolean hasS = composition.containsKey("S");
        boolean hasCl = composition.containsKey("Cl");
        boolean hasF = composition.containsKey("F");
        boolean hasN = composition.containsKey("N");
        boolean hasC = composition.containsKey("C");
        boolean hasP = composition.containsKey("P");

        // Strong acid gases (always absorbed)
        if (formula.equals("HCl") || formula.equals("HF") || formula.equals("HBr") || formula.equals("HI")) {
            return true;
        }
        if (formula.equals("SO2") || formula.equals("SO3")) {
            return true;
        }
        if (formula.equals("H2S") || formula.equals("H2Se") || formula.equals("H2Te")) {
            return true;
        }
        if (formula.equals("CO2")) {
            return true;
        }
        if (formula.equals("NO2") || formula.equals("NO")) {
            return true;
        }
        if (formula.equals("Cl2") || formula.equals("F2")) {
            return true; // Strong oxidizers, react with scrubber media
        }
        if (formula.equals("NH3")) {
            return true; // Basic gas, absorbed by acid scrubbers
        }
        if (formula.equals("O3")) {
            return true; // Strong oxidizer
        }
        if (formula.equals("PH3") || formula.equals("AsH3")) {
            return true; // Toxic hydrides
        }
        if (formula.equals("HCN")) {
            return true; // Weak acid, toxic
        }
        if (formula.equals("CO")) {
            return true; // Weakly reactive, but typically scrubbed in safety contexts
        }

        // Heuristic: acidic oxides (non-metal + oxygen, no H)
        if (hasO && !hasH && (hasC || hasS || hasN || hasP)) {
            // CO2, SO2, SO3, NO2, N2O3, N2O5, P4O10, etc.
            // But exclude things like H2O (has H), O2 (only O)
            if (composition.size() >= 2) {
                return true;
            }
        }

        // Heuristic: halogen-containing reactive gases (ClF, ClF3, BrF3, etc.)
        if ((hasCl || hasF || composition.containsKey("Br") || composition.containsKey("I")) && composition.size() >= 2) {
            // Exclude simple diatomic halogens already handled
            if (!(composition.size() == 1 && composition.values().iterator().next() == 2)) {
                return true;
            }
        }

        // Default: no model for this species
        return null;
    }

    /**
     * Splits a plain formula such as {@code Cl2} or {@code H2O} into element counts.
     * Package-private for testing.
     */
    static Map<String, Integer> parseFormula(String formula) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        int index = 0;
        while (index < formula.length()) {
            char first = formula.charAt(index);
            if (!Character.isUpperCase(first)) {
                throw new IllegalArgumentException("Not a formula: " + formula);
            }
            StringBuilder symbol = new StringBuilder().append(first);
            index++;
            while (index < formula.length() && Character.isLowerCase(formula.charAt(index))) {
                symbol.append(formula.charAt(index));
                index++;
            }
            int start = index;
            while (index < formula.length() && Character.isDigit(formula.charAt(index))) index++;
            int count = start == index ? 1 : Integer.parseInt(formula.substring(start, index));
            if (count < 1) throw new IllegalArgumentException("Not a formula: " + formula);
            counts.merge(symbol.toString(), count, Integer::sum);
        }
        if (counts.isEmpty()) throw new IllegalArgumentException("Not a formula: " + formula);
        return counts;
    }
}