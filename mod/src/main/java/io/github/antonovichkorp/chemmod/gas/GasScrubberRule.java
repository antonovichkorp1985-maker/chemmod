package io.github.antonovichkorp.chemmod.gas;

import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.model.Element;
import io.github.antonovichkorp.chemmod.core.model.ElementTable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Property-based gas scrubber selectivity rule.
 *
 * <p>No substance lookup tables. Selectivity is derived strictly from element properties in
 * {@link ElementTable} (valences, valence electrons, electronegativity) and molecular composition:
 * noble gases and non-polar diatomics/hydrocarbons pass through; halogens, reactive chalcogen
 * allotropes, acidic/basic/pnictide hydrides, non-metal oxides, and reactive halides/cyanides
 * are absorbed. Unknown species return {@code null} (NO_MODEL) rather than a guessed boolean.
 */
public final class GasScrubberRule {
    private static final ElementTable ELEMENTS = ElementTable.defaultTable();

    /** Cached results for evaluated species formulas. */
    private final Map<String, Boolean> cache = new LinkedHashMap<>();

    /** Default instance using built-in property model. */
    public static final GasScrubberRule DEFAULT = new GasScrubberRule();

    private GasScrubberRule() {}

    /**
     * Returns {@code true} if the scrubber should absorb this species, {@code false} if it should
     * pass through, and {@code null} if the model has no opinion (unknown chemistry).
     */
    public Boolean shouldAbsorb(String formula) {
        if (cache.containsKey(formula)) return cache.get(formula);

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

        List<Element> elements = new ArrayList<>(composition.size());
        for (String symbol : composition.keySet()) {
            Element element = ELEMENTS.find(symbol);
            if (element == null) return null;
            elements.add(element);
        }

        // Single-element gases: derived from valence count and periodic group (valence electrons)
        if (elements.size() == 1) {
            Element element = elements.get(0);
            int count = composition.get(element.getSymbol());
            // Noble gases (only valence 0) are chemically inert
            if (element.getValences().size() == 1 && element.getValences().get(0) == 0) {
                return false;
            }
            // Group 17 diatomic/polyatomic halogens are strong oxidizers
            if (element.getValenceElectrons() == 7) {
                return true;
            }
            // Non-polar homonuclear diatomics (H2, N2, O2) pass through
            if (count == 2) {
                return false;
            }
            // Polyatomic reactive chalcogen allotropes (e.g. O3) are strong oxidizers
            if (count >= 3 && element.getValenceElectrons() == 6) {
                return true;
            }
            return null;
        }

        boolean hasH = composition.containsKey("H");
        boolean hasO = composition.containsKey("O");
        boolean hasC = composition.containsKey("C");
        boolean hasN = composition.containsKey("N");

        // Pure hydrocarbons (C + H only): non-polar, not absorbed by acid/base scrubbers
        boolean onlyCarbonHydrogen = elements.stream()
            .allMatch(e -> e.getAtomicNumber() == 1 || e.getAtomicNumber() == 6);
        if (onlyCarbonHydrogen) {
            return false;
        }

        // Neutral water vapour (H2O) does not react with scrubber media
        if (elements.size() == 2 && hasH && hasO && composition.get("H") == 2 && composition.get("O") == 1) {
            return false;
        }

        // Binary reactive hydrides of group 15-17 non-metals (HX, H2S/H2Se, NH3/PH3/AsH3)
        if (elements.size() == 2 && hasH) {
            Element partner = elements.stream().filter(e -> e.getAtomicNumber() != 1).findFirst().orElse(null);
            if (partner != null && partner.getValenceElectrons() >= 5 && partner.getValenceElectrons() <= 7) {
                return true;
            }
        }

        // Non-metal oxides (no H, contains O and at least one other electronegative non-metal)
        if (hasO && !hasH) {
            boolean allNonMetal = elements.stream().allMatch(e -> {
                Double en = e.getElectronegativity();
                return en != null && en >= 1.8;
            });
            if (allNonMetal) {
                return true;
            }
        }

        // Reactive halogen-bearing compounds (acid halides, interhalogens, hydrolyzing halides)
        boolean hasHalogen = elements.stream().anyMatch(e -> e.getValenceElectrons() == 7);
        if (hasHalogen) {
            return true;
        }

        // Volatile cyanides / nitriles (H + C + N)
        if (hasH && hasC && hasN && elements.size() == 3) {
            return true;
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