package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.core.CommonSubstance;
import io.github.antonovichkorp.chemmod.core.CommonSubstances;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.chemistry.ReferenceMoleculeCatalog;
import io.github.antonovichkorp.chemmod.core.chemistry.ReactionSpeciesCatalog;
import io.github.antonovichkorp.chemmod.core.material.MaterialItemExports;
import io.github.antonovichkorp.chemmod.core.material.MaterialItemSpec;
import io.github.antonovichkorp.chemmod.core.mixture.MolecularMixture;
import io.github.antonovichkorp.chemmod.core.reaction.MolecularPortion;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.List;

public final class ChemItems {
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, ChemMod.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS =
        DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ChemMod.MOD_ID);

    public static final DeferredHolder<Item, SubstanceVialItem> SUBSTANCE_VIAL = ITEMS.register(
        "substance_vial",
        () -> new SubstanceVialItem(new Item.Properties().stacksTo(16))
    );

    public static final DeferredHolder<Item, SteelFlaskItem> STEEL_FLASK = ITEMS.register(
        "steel_flask",
        () -> new SteelFlaskItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredHolder<Item, ChemicalReferenceBookItem> REFERENCE_BOOK = ITEMS.register(
        "chemical_reference_book",
        () -> new ChemicalReferenceBookItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredHolder<Item, BlockItem> NATIVE_COPPER_ORE = ITEMS.register(
        "native_copper_ore",
        () -> new BlockItem(ChemBlocks.NATIVE_COPPER_ORE.get(), new Item.Properties())
    );

    public static final DeferredHolder<Item, MaterialBlockItem> COPPER_BLOCK = ITEMS.register(
        "copper_block",
        () -> new MaterialBlockItem(
            new Item.Properties()
                .stacksTo(1)
                .component(ChemComponents.MATERIAL_BATCH.get(), CopperStorageBlockEntity.defaultBatch()),
            ChemBlocks.COPPER_BLOCK.get(),
            CopperStorageBlockEntity.MATERIAL_ID,
            CopperStorageBlockEntity.FORM
        )
    );

    public static final DeferredHolder<Item, BlockItem> STONE_MORTAR = ITEMS.register(
        "stone_mortar",
        () -> new BlockItem(ChemBlocks.STONE_MORTAR.get(), new Item.Properties())
    );

    public static final DeferredHolder<Item, BlockItem> GAS_TANK = ITEMS.register(
        "gas_tank",
        () -> new BlockItem(ChemBlocks.GAS_TANK.get(), new Item.Properties())
    );

    public static final DeferredHolder<Item, BlockItem> ORE_WASHER = ITEMS.register(
        "ore_washer",
        () -> new BlockItem(ChemBlocks.ORE_WASHER.get(), new Item.Properties())
    );

    public static final DeferredHolder<Item, BlockItem> ORE_SEPARATOR = ITEMS.register(
        "ore_separator",
        () -> new BlockItem(ChemBlocks.ORE_SEPARATOR.get(), new Item.Properties())
    );

    public static final DeferredHolder<Item, BlockItem> REFRACTORY_FURNACE = ITEMS.register(
        "refractory_furnace",
        () -> new BlockItem(ChemBlocks.REFRACTORY_FURNACE.get(), new Item.Properties())
    );

    public static final DeferredHolder<Item, BlockItem> CHEMICAL_REACTOR = ITEMS.register(
        "chemical_reactor",
        () -> new BlockItem(ChemBlocks.CHEMICAL_REACTOR.get(), new Item.Properties().stacksTo(1))
    );

    public static final DeferredHolder<Item, BlockItem> INGOT_MOLD = ITEMS.register(
        "ingot_mold",
        () -> new BlockItem(ChemBlocks.INGOT_MOLD.get(), new Item.Properties())
    );

    public static final DeferredHolder<Item, BlockItem> METALWORKING_BENCH = ITEMS.register(
        "metalworking_bench",
        () -> new BlockItem(ChemBlocks.METALWORKING_BENCH.get(), new Item.Properties())
    );

    public static final DeferredHolder<Item, BlockItem> SCRUBBER = ITEMS.register(
        "scrubber",
        () -> new BlockItem(ChemBlocks.SCRUBBER.get(), new Item.Properties())
    );

    public static final DeferredHolder<Item, GasMaskItem> GAS_MASK = ITEMS.register(
        "gas_mask",
        () -> new GasMaskItem(new Item.Properties().stacksTo(1))
    );

    public static final DeferredHolder<Item, RespiratorFilterItem> RESPIRATOR_FILTER = ITEMS.register(
        "respirator_filter",
        () -> new RespiratorFilterItem(new Item.Properties().stacksTo(16))
    );

    public static final DeferredHolder<Item, Item> CERAMIC_CRUCIBLE = ITEMS.register(
        "ceramic_crucible",
        () -> new Item(new Item.Properties().stacksTo(16))
    );

    public static final DeferredHolder<Item, Item> METALWORKING_HAMMER = ITEMS.register(
        "metalworking_hammer",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    public static final DeferredHolder<Item, Item> METALWORKING_CHISEL = ITEMS.register(
        "metalworking_chisel",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    public static final DeferredHolder<Item, Item> DRAWPLATE = ITEMS.register(
        "drawplate",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    public static final DeferredHolder<Item, DosimeterItem> DOSIMETER = ITEMS.register(
        "dosimeter",
        () -> new DosimeterItem(new Item.Properties().stacksTo(1))
    );

    /** A one-gram, 100% thorium-232 sealed creative calibration sample. */
    public static final DeferredHolder<Item, RadioactiveSampleItem> THORIUM_232_REFERENCE_SOURCE = ITEMS.register(
        "thorium_232_reference_source",
        () -> new RadioactiveSampleItem(new Item.Properties()
            .stacksTo(1)
            .component(
                ChemComponents.RADIOACTIVE_CONTENTS.get(),
                new RadioactiveContents(RadiationNuclides.THORIUM_232, 1_000_000L, true)
            ))
    );

    public static final DeferredHolder<Item, LaboratoryHolderItem> TEST_TUBE_RACK = ITEMS.register(
        "test_tube_rack", () -> new LaboratoryHolderItem(new Item.Properties().stacksTo(16), true));
    public static final DeferredHolder<Item, LaboratoryHolderItem> LABORATORY_TRAY = ITEMS.register(
        "laboratory_tray", () -> new LaboratoryHolderItem(new Item.Properties().stacksTo(16), false));

    public static final DeferredHolder<Item, BlockItem> CABLE_TERMINAL_BARE = ITEMS.register(
        "cable_terminal_bare", () -> new BlockItem(ChemBlocks.CABLE_TERMINAL_BARE.get(), new Item.Properties().stacksTo(64)));
    public static final DeferredHolder<Item, BlockItem> CABLE_TERMINAL_INSULATED = ITEMS.register(
        "cable_terminal_insulated", () -> new BlockItem(ChemBlocks.CABLE_TERMINAL_INSULATED.get(), new Item.Properties().stacksTo(64)));
    public static final DeferredHolder<Item, BlockItem> GALVANIC_BATTERY = ITEMS.register(
        "galvanic_battery", () -> new BlockItem(ChemBlocks.GALVANIC_BATTERY.get(), new Item.Properties().stacksTo(16)));
    public static final DeferredHolder<Item, BlockItem> DYNAMO_GENERATOR = ITEMS.register(
        "dynamo_generator", () -> new BlockItem(ChemBlocks.DYNAMO_GENERATOR.get(), new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<Item, BlockItem> ELECTRIC_HEATER = ITEMS.register(
        "electric_heater", () -> new BlockItem(ChemBlocks.ELECTRIC_HEATER.get(), new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<Item, BlockItem> GAS_SENSOR = ITEMS.register(
        "gas_sensor", () -> new BlockItem(ChemBlocks.GAS_SENSOR.get(), new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<Item, BlockItem> THERMO_SENSOR = ITEMS.register(
        "thermo_sensor", () -> new BlockItem(ChemBlocks.THERMO_SENSOR.get(), new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<Item, BlockItem> FE_POWER_GATEWAY = ITEMS.register(
        "fe_power_gateway", () -> new BlockItem(ChemBlocks.FE_POWER_GATEWAY.get(), new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<Item, BlockItem> RELAY_CONTACTOR = ITEMS.register(
        "relay_contactor", () -> new BlockItem(ChemBlocks.RELAY_CONTACTOR.get(), new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<Item, BlockItem> ELECTRIC_VALVE = ITEMS.register(
        "electric_valve", () -> new BlockItem(ChemBlocks.ELECTRIC_VALVE.get(), new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<Item, BlockItem> SHIELDED_CABLE_TERMINAL = ITEMS.register(
        "shielded_cable_terminal", () -> new BlockItem(ChemBlocks.SHIELDED_CABLE_TERMINAL.get(), new Item.Properties().stacksTo(64)));
    public static final DeferredHolder<Item, BlockItem> TELEMETRY_CHANNEL = ITEMS.register(
        "telemetry_channel", () -> new BlockItem(ChemBlocks.TELEMETRY_CHANNEL.get(), new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<Item, BlockItem> PLC_CONTROLLER = ITEMS.register(
        "plc_controller", () -> new BlockItem(ChemBlocks.PLC_CONTROLLER.get(), new Item.Properties().stacksTo(1)));

    private static final List<MaterialItemRegistration> MATERIAL_ITEMS = registerMaterialItems();
    private static final List<MoltenItemRegistration> MOLTEN_ITEMS = registerMoltenItems();

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN_TAB = TABS.register(
        "main",
        () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.chemmod"))
            .icon(() -> vial("вода"))
            .displayItems((parameters, output) -> {
                output.accept(new ItemStack(SUBSTANCE_VIAL.get()));
                output.accept(new ItemStack(STEEL_FLASK.get()));
                output.accept(new ItemStack(REFERENCE_BOOK.get()));
                // Show only participants in actual applications of authored reaction rules,
                // plus explicit rule co-reactants and products. The name directory is not the
                // source of this user-facing list; generic rules are not treated as infinite lists.
                ReferenceMoleculeCatalog.INSTANCE.sortedMolecules(ReactionSpeciesCatalog.INSTANCE.all())
                    .forEach(molecule -> output.accept(reactionSample(molecule)));
                output.accept(mixtureVial("вода", "этанол"));
                output.accept(new ItemStack(NATIVE_COPPER_ORE.get()));
                output.accept(copperStorageBlockStack(CopperStorageBlockEntity.defaultBatch()));
                output.accept(new ItemStack(STONE_MORTAR.get()));
                output.accept(new ItemStack(ORE_WASHER.get()));
                output.accept(new ItemStack(ORE_SEPARATOR.get()));
                output.accept(new ItemStack(REFRACTORY_FURNACE.get()));
                output.accept(new ItemStack(CHEMICAL_REACTOR.get()));
                output.accept(new ItemStack(TEST_TUBE_RACK.get()));
                output.accept(new ItemStack(LABORATORY_TRAY.get()));
                output.accept(new ItemStack(INGOT_MOLD.get()));
                output.accept(new ItemStack(METALWORKING_BENCH.get()));
                output.accept(new ItemStack(CERAMIC_CRUCIBLE.get()));
                output.accept(new ItemStack(METALWORKING_HAMMER.get()));
                output.accept(new ItemStack(METALWORKING_CHISEL.get()));
                output.accept(new ItemStack(DRAWPLATE.get()));
                output.accept(new ItemStack(DOSIMETER.get()));
                output.accept(new ItemStack(THORIUM_232_REFERENCE_SOURCE.get()));
                output.accept(new ItemStack(GAS_MASK.get()));
                output.accept(new ItemStack(RESPIRATOR_FILTER.get()));
                output.accept(new ItemStack(CABLE_TERMINAL_BARE.get()));
                output.accept(new ItemStack(CABLE_TERMINAL_INSULATED.get()));
                output.accept(new ItemStack(GALVANIC_BATTERY.get()));
                output.accept(new ItemStack(DYNAMO_GENERATOR.get()));
                output.accept(new ItemStack(ELECTRIC_HEATER.get()));
                output.accept(new ItemStack(GAS_SENSOR.get()));
                output.accept(new ItemStack(THERMO_SENSOR.get()));
                output.accept(new ItemStack(FE_POWER_GATEWAY.get()));
                output.accept(new ItemStack(RELAY_CONTACTOR.get()));
                output.accept(new ItemStack(ELECTRIC_VALVE.get()));
                output.accept(new ItemStack(SHIELDED_CABLE_TERMINAL.get()));
                output.accept(new ItemStack(TELEMETRY_CHANNEL.get()));
                output.accept(new ItemStack(PLC_CONTROLLER.get()));
                MATERIAL_ITEMS.forEach(registration -> output.accept(new ItemStack(registration.holder().get())));
                MOLTEN_ITEMS.forEach(registration -> output.accept(defaultMoltenStack(registration)));
            })
            .build()
    );

    /** Second creative tab exposing the full Periodic Table (all 118 elements) and core inorganic reagents. */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> PERIODIC_TAB = TABS.register(
        "periodic_table",
        () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.chemmod.periodic_table"))
            .icon(() -> vialFromStructure("[Na]", 1_000_000L, 1_000_000))
            .displayItems((parameters, output) -> {
                for (var element : io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine.periodicTableElements()) {
                    String smiles = io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw.elementalFormSmiles(element);
                    try {
                        Molecule mol = Molecule.Companion.fromSMILESlike(smiles);
                        if (mol.validate().isEmpty()) {
                            ItemStack stack = vialFromStructure(mol.structuralWitness(), 1_000_000L, 1_000_000);
                            stack.set(DataComponents.CUSTOM_NAME, Component.literal(
                                element.getAtomicNumber() + " " + element.getSymbol() + " — " + element.getName()
                                    + " (" + mol.formula() + ")"
                            ));
                            output.accept(stack);
                        }
                    } catch (IllegalArgumentException ignored) {
                        // Skip any element whose monatomic form is not accepted by validator
                    }
                }
                // Key inorganic acids, bases, oxides, and salts for immediate live experimentation
                String[] reagents = {
                    "Cl", "F", "O=S(=O)(O)O", "O=N(=O)O", "O=P(O)(O)O", "OO",
                    "[Na]O", "[K]O", "O[Ca]O", "O=[Ca]", "O=[Cu]",
                    "[Na]Cl", "[Na]OS(=O)(=O)O[Na]", "O=N(=O)O[K]",
                    "Cl[Fe]Cl", "Cl[Fe](Cl)Cl", "Cl[Cu]Cl", "Cl[Zn]Cl", "Cl[Al](Cl)Cl", "Cl[Mg]Cl", "Cl[Ca]Cl"
                };
                for (String s : reagents) {
                    try {
                        Molecule mol = Molecule.Companion.fromSMILESlike(s);
                        if (mol.validate().isEmpty()) {
                            output.accept(reactionSample(mol));
                        }
                    } catch (IllegalArgumentException ignored) {}
                }
            })
            .build()
    );

    private static List<MaterialItemRegistration> registerMaterialItems() {
        List<MaterialItemRegistration> registrations = new ArrayList<>();
        for (MaterialItemSpec spec : MaterialItemExports.bundledSolidForms()) {
            DeferredHolder<Item, MaterialFormItem> holder = ITEMS.register(
                spec.getRegistryPath(),
                () -> new MaterialFormItem(
                    new Item.Properties()
                        .stacksTo(64)
                        .component(ChemComponents.MATERIAL_BATCH.get(), defaultBatch(spec)),
                    spec.getMaterialId(),
                    spec.getFormName()
                )
            );
            registrations.add(new MaterialItemRegistration(spec, holder));
        }
        return List.copyOf(registrations);
    }

    private static List<MoltenItemRegistration> registerMoltenItems() {
        List<MoltenItemRegistration> registrations = new ArrayList<>();
        for (MaterialItemSpec spec : MaterialItemExports.bundledMoltenContainers()) {
            DeferredHolder<Item, MoltenMaterialItem> holder = ITEMS.register(
                spec.getRegistryPath(),
                () -> new MoltenMaterialItem(
                    new Item.Properties()
                        .stacksTo(1)
                        .component(ChemComponents.MATERIAL_BATCH.get(), defaultBatch(spec))
                        .component(ChemComponents.MATERIAL_TEMPERATURE.get(), 1_357_770),
                    spec.getMaterialId()
                )
            );
            registrations.add(new MoltenItemRegistration(spec, holder));
        }
        return List.copyOf(registrations);
    }

    private static ItemStack defaultMoltenStack(MoltenItemRegistration registration) {
        return new ItemStack(registration.holder().get());
    }

    private static MaterialBatchContents defaultBatch(MaterialItemSpec spec) {
        long massMicrograms = switch (spec.getFormName()) {
            case "NUGGET" -> 125_000_000L;
            case "BLOCK" -> CopperStorageBlockEntity.MASS_MICROGRAMS;
            // A coupon is a one-gram reference sample; it is not a kilogram ingot alias.
            case "CATALYST_COUPON" -> 1_000_000L;
            default -> 1_000_000_000L;
        };
        return new MaterialBatchContents(spec.getMaterialId(), spec.getFormName(), massMicrograms);
    }

    private ChemItems() {}

    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
        TABS.register(eventBus);
    }

    public static ItemStack vial(String input) {
        CommonSubstance common = CommonSubstances.INSTANCE.find(input);
        String structure = common == null ? CommonSubstances.INSTANCE.resolve(input) : common.getStructure();
        return vialFromStructure(structure, 1_000_000L, 1_000_000);
    }

    private static ItemStack reactionSample(Molecule molecule) {
        ItemStack sample = vialFromStructure(molecule.structuralWitness(), 1_000_000L, 1_000_000);
        if (CommonSubstances.INSTANCE.findByCanonicalKey(molecule.canonicalKey()) == null) {
            sample.set(DataComponents.CUSTOM_NAME, Component.translatable(
                "substance.chemmod.reaction_derived_with_formula", molecule.formula()));
        }
        return sample;
    }

    public static ItemStack vialFromStructure(String structure, long micromoles, int purityPpm) {
        ItemStack stack = new ItemStack(SUBSTANCE_VIAL.get());
        stack.set(ChemComponents.SUBSTANCE.get(), new SubstanceContents(structure, micromoles, purityPpm));
        return stack;
    }

    /** Create a vial from exact core composition without inventing an unnamed impurity field. */
    public static ItemStack vialFromMolecularMixture(MolecularMixture mixture) {
        VialContentsState contents = VialContentsState.fromMolecularMixture(mixture);
        if (contents.isEmpty()) throw new IllegalArgumentException("A vial cannot be created from an empty mixture");
        ItemStack stack = new ItemStack(SUBSTANCE_VIAL.get());
        contents.applyTo(stack);
        return stack;
    }

    /** Convenience constructor for explicit pure reference components (for example, creative calibration stacks). */
    public static ItemStack mixtureVial(String... inputs) {
        if (inputs == null || inputs.length < 2) {
            throw new IllegalArgumentException("A mixture vial needs at least two input structures");
        }
        List<MolecularPortion> portions = new ArrayList<>();
        for (String input : inputs) {
            CommonSubstance common = CommonSubstances.INSTANCE.find(input);
            String structure = common == null ? CommonSubstances.INSTANCE.resolve(input) : common.getStructure();
            SubstanceContents contents = new SubstanceContents(structure, 1_000_000L, 1_000_000);
            portions.add(new MolecularPortion(contents.molecule(), contents.micromoles()));
        }
        return vialFromMolecularMixture(new MolecularMixture(portions));
    }

    public static ItemStack waterSample(long micromoles, WaterSampleData analysis) {
        ItemStack stack = new ItemStack(SUBSTANCE_VIAL.get());
        stack.set(ChemComponents.SUBSTANCE.get(), new SubstanceContents("O", micromoles, analysis));
        return stack;
    }

    /** Copies a physical batch into another canonical form without changing one microgram of composition. */
    public static ItemStack materialStack(
        MaterialBatchContents input,
        String outputForm,
        long outputMassMicrograms
    ) {
        if (input.massMicrograms() != outputMassMicrograms) {
            throw new IllegalArgumentException("Form-only material conversion cannot change physical mass");
        }
        return materialStack(new MaterialBatchContents(
            input.materialId(),
            outputForm,
            outputMassMicrograms,
            input.primaryMassMicrograms(),
            input.impurityMassMicrograms()
        ));
    }

    /** Creates a canonical item from an already measured batch, for processes that alter composition. */
    public static ItemStack materialStack(MaterialBatchContents batch) {
        if (CopperStorageBlockEntity.FORM.equals(batch.form())
            && CopperStorageBlockEntity.MATERIAL_ID.equals(batch.materialId())) {
            return copperStorageBlockStack(batch);
        }
        for (MaterialItemRegistration registration : MATERIAL_ITEMS) {
            MaterialItemSpec spec = registration.spec();
            if (spec.getMaterialId().equals(batch.materialId()) && spec.getFormName().equals(batch.form())) {
                ItemStack result = new ItemStack(registration.holder().get());
                result.set(ChemComponents.MATERIAL_BATCH.get(), batch);
                return result;
            }
        }
        return ItemStack.EMPTY;
    }

    /** Creates the only supported placeable material form while retaining the exact material batch. */
    public static ItemStack copperStorageBlockStack(MaterialBatchContents batch) {
        if (!CopperStorageBlockEntity.MATERIAL_ID.equals(batch.materialId())
            || !CopperStorageBlockEntity.FORM.equals(batch.form())
            || batch.massMicrograms() != CopperStorageBlockEntity.MASS_MICROGRAMS) {
            return ItemStack.EMPTY;
        }
        ItemStack result = new ItemStack(COPPER_BLOCK.get());
        result.set(ChemComponents.MATERIAL_BATCH.get(), batch);
        return result;
    }

    public static ItemStack moltenStack(
        MaterialBatchContents input,
        String outputForm,
        long outputMassMicrograms,
        int temperatureMillikelvin
    ) {
        if (input.massMicrograms() != outputMassMicrograms) {
            throw new IllegalArgumentException("Melting cannot change physical batch mass");
        }
        for (MoltenItemRegistration registration : MOLTEN_ITEMS) {
            MaterialItemSpec spec = registration.spec();
            if (spec.getMaterialId().equals(input.materialId()) && spec.getFormName().equals(outputForm)) {
                ItemStack result = new ItemStack(registration.holder().get());
                result.set(ChemComponents.MATERIAL_BATCH.get(), new MaterialBatchContents(
                    input.materialId(),
                    outputForm,
                    outputMassMicrograms,
                    input.primaryMassMicrograms(),
                    input.impurityMassMicrograms()
                ));
                result.set(ChemComponents.MATERIAL_TEMPERATURE.get(), temperatureMillikelvin);
                return result;
            }
        }
        return ItemStack.EMPTY;
    }

    private record MaterialItemRegistration(
        MaterialItemSpec spec,
        DeferredHolder<Item, MaterialFormItem> holder
    ) {}

    private record MoltenItemRegistration(
        MaterialItemSpec spec,
        DeferredHolder<Item, MoltenMaterialItem> holder
    ) {}
}
