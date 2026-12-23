package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.CableTerminalBlock;
import io.github.antonovichkorp.chemmod.content.DynamoGeneratorBlock;
import io.github.antonovichkorp.chemmod.content.ElectricHeaterBlock;
import io.github.antonovichkorp.chemmod.content.ElectricValveBlock;
import io.github.antonovichkorp.chemmod.content.FePowerGatewayBlock;
import io.github.antonovichkorp.chemmod.content.GalvanicBatteryBlock;
import io.github.antonovichkorp.chemmod.content.GasSensorBlock;
import io.github.antonovichkorp.chemmod.content.PlcControllerBlock;
import io.github.antonovichkorp.chemmod.content.RelayContactorBlock;
import io.github.antonovichkorp.chemmod.content.ShieldedCableTerminalBlock;
import io.github.antonovichkorp.chemmod.content.TelemetryChannelBlock;
import io.github.antonovichkorp.chemmod.content.ThermoSensorBlock;
import io.github.antonovichkorp.chemmod.integration.create.ScrubberBlock;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;

/** Blocks owned by ChemMod. World placement remains data-driven. */
public final class ChemBlocks {
    private static final DeferredRegister<Block> BLOCKS =
        DeferredRegister.create(Registries.BLOCK, ChemMod.MOD_ID);

    public static final DeferredHolder<Block, Block> NATIVE_COPPER_ORE = BLOCKS.register(
        "native_copper_ore",
        () -> new Block(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.STONE)
                .requiresCorrectToolForDrops()
                .strength(3.0F, 3.0F)
                .sound(SoundType.STONE)
        )
    );

    public static final DeferredHolder<Block, CopperStorageBlock> COPPER_BLOCK = BLOCKS.register(
        "copper_block",
        () -> new CopperStorageBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(5.0F, 6.0F)
                .sound(SoundType.METAL)
        )
    );

    public static final DeferredHolder<Block, StoneMortarBlock> STONE_MORTAR = BLOCKS.register(
        "stone_mortar",
        () -> new StoneMortarBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.STONE)
                .strength(2.0F, 6.0F)
                .sound(SoundType.STONE)
                .noOcclusion()
        )
    );

    public static final DeferredHolder<Block, GasTankBlock> GAS_TANK = BLOCKS.register(
        "gas_tank",
        () -> new GasTankBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(3.0F, 6.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    public static final DeferredHolder<Block, OreWasherBlock> ORE_WASHER = BLOCKS.register(
        "ore_washer",
        () -> new OreWasherBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.STONE)
                .requiresCorrectToolForDrops()
                .strength(3.0F, 6.0F)
                .sound(SoundType.STONE)
        )
    );

    public static final DeferredHolder<Block, OreSeparatorBlock> ORE_SEPARATOR = BLOCKS.register(
        "ore_separator",
        () -> new OreSeparatorBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(3.0F, 6.0F)
                .sound(SoundType.METAL)
        )
    );

    public static final DeferredHolder<Block, RefractoryFurnaceBlock> REFRACTORY_FURNACE = BLOCKS.register(
        "refractory_furnace",
        () -> new RefractoryFurnaceBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_BROWN)
                .requiresCorrectToolForDrops()
                .strength(3.5F, 6.0F)
                .sound(SoundType.DEEPSLATE_BRICKS)
        )
    );

    public static final DeferredHolder<Block, ReflowOvenBlock> REFLOW_OVEN = BLOCKS.register(
        "reflow_oven",
        () -> new ReflowOvenBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_LIGHT_GRAY)
                .requiresCorrectToolForDrops()
                .strength(3.0F, 6.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    public static final DeferredHolder<Block, IngotMoldBlock> INGOT_MOLD = BLOCKS.register(
        "ingot_mold",
        () -> new IngotMoldBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.STONE)
                .strength(2.5F, 6.0F)
                .sound(SoundType.STONE)
                .noOcclusion()
        )
    );

    public static final DeferredHolder<Block, MetalworkingBenchBlock> METALWORKING_BENCH = BLOCKS.register(
        "metalworking_bench",
        () -> new MetalworkingBenchBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.WOOD)
                .strength(2.5F, 6.0F)
                .sound(SoundType.WOOD)
        )
    );

    public static final DeferredHolder<Block, LaboratoryHolderBlock> LABORATORY_HOLDER = BLOCKS.register(
        "laboratory_holder", () -> new LaboratoryHolderBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.METAL).strength(1.0F).sound(SoundType.METAL).noOcclusion()
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));

    /** E0: bare cable terminal block — contacts, shorts, arcs; no redstone ever. */
    public static final DeferredHolder<Block, CableTerminalBlock> CABLE_TERMINAL_BARE = BLOCKS.register(
        "cable_terminal_bare",
        () -> new CableTerminalBlock(false,
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(1.0F, 3.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** E0: insulated cable terminal block — safe to touch within insulation limits. */
    public static final DeferredHolder<Block, CableTerminalBlock> CABLE_TERMINAL_INSULATED = BLOCKS.register(
        "cable_terminal_insulated",
        () -> new CableTerminalBlock(true,
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_GRAY)
                .requiresCorrectToolForDrops()
                .strength(1.0F, 3.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** E1: galvanic battery block — electrochemical EMF source, no redstone. */
    public static final DeferredHolder<Block, GalvanicBatteryBlock> GALVANIC_BATTERY = BLOCKS.register(
        "galvanic_battery",
        () -> new GalvanicBatteryBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(2.0F, 4.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** E1: dynamo generator block — mechanical shaft input to EMF, no redstone. */
    public static final DeferredHolder<Block, DynamoGeneratorBlock> DYNAMO_GENERATOR = BLOCKS.register(
        "dynamo_generator",
        () -> new DynamoGeneratorBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(3.0F, 5.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** E1: electric heater block — converts I^2*R power to heat, no redstone. */
    public static final DeferredHolder<Block, ElectricHeaterBlock> ELECTRIC_HEATER = BLOCKS.register(
        "electric_heater",
        () -> new ElectricHeaterBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(2.0F, 4.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** E2: gas sensor — reads composition, pressure, combustible and toxic fraction from WorldGasField. */
    public static final DeferredHolder<Block, GasSensorBlock> GAS_SENSOR = BLOCKS.register(
        "gas_sensor",
        () -> new GasSensorBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(1.0F, 3.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** E2: thermo sensor — reads apparatus body temperature and environment temperature. */
    public static final DeferredHolder<Block, ThermoSensorBlock> THERMO_SENSOR = BLOCKS.register(
        "thermo_sensor",
        () -> new ThermoSensorBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(1.0F, 3.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** E2: FE power gateway — converts Forge Energy (FE/RF) to Kirchhoff network EMF. */
    public static final DeferredHolder<Block, FePowerGatewayBlock> FE_POWER_GATEWAY = BLOCKS.register(
        "fe_power_gateway",
        () -> new FePowerGatewayBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(3.0F, 5.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** E3: relay contactor — coil-controlled high-power switch, no redstone. */
    public static final DeferredHolder<Block, RelayContactorBlock> RELAY_CONTACTOR = BLOCKS.register(
        "relay_contactor",
        () -> new RelayContactorBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(2.0F, 4.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** E3: electric valve — voltage-actuated gas/fluid flow control, no redstone. */
    public static final DeferredHolder<Block, ElectricValveBlock> ELECTRIC_VALVE = BLOCKS.register(
        "electric_valve",
        () -> new ElectricValveBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(2.0F, 4.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** E3: shielded cable terminal — high-insulation, shielded conductor for telemetry. */
    public static final DeferredHolder<Block, ShieldedCableTerminalBlock> SHIELDED_CABLE_TERMINAL = BLOCKS.register(
        "shielded_cable_terminal",
        () -> new ShieldedCableTerminalBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_LIGHT_GRAY)
                .requiresCorrectToolForDrops()
                .strength(1.0F, 3.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** E3: telemetry channel — digital data over power lines, 8 channels @ 9600 baud. */
    public static final DeferredHolder<Block, TelemetryChannelBlock> TELEMETRY_CHANNEL = BLOCKS.register(
        "telemetry_channel",
        () -> new TelemetryChannelBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_LIGHT_GRAY)
                .requiresCorrectToolForDrops()
                .strength(1.0F, 3.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** E4: PLC controller — evaluates up to 32 hysteresis rules over sensor inputs to drive outputs. */
    public static final DeferredHolder<Block, PlcControllerBlock> PLC_CONTROLLER = BLOCKS.register(
        "plc_controller",
        () -> new PlcControllerBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .requiresCorrectToolForDrops()
                .strength(2.0F, 4.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** Passive filtration block that selectively absorbs reactive gases. */
    public static final DeferredHolder<Block, ScrubberBlock> SCRUBBER = BLOCKS.register(
        "scrubber",
        () -> new ScrubberBlock()
    );

    /** Sub-block 16x16 pixel-grid conductive wire & nanoscale chip interconnect surface. */
    public static final DeferredHolder<Block, WireTraceBlock> WIRE_TRACE = BLOCKS.register(
        "wire_trace",
        () -> new WireTraceBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(0.8F, 2.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
        )
    );

    /** Natural underground crude oil reservoir seam (generates in Overworld strata). */
    public static final DeferredHolder<Block, GeologicalDepositBlock> OIL_SHALE_DEPOSIT = BLOCKS.register(
        "oil_shale_deposit",
        () -> new GeologicalDepositBlock(
            GeologicalDepositBlock.DepositKind.CRUDE_OIL,
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_BLACK)
                .requiresCorrectToolForDrops()
                .strength(3.0F, 3.0F)
                .sound(SoundType.DEEPSLATE)
        )
    );

    /** Pressurized underground natural gas pocket (vents CH4/C2H6/H2S into WorldGasField when tapped or mined). */
    public static final DeferredHolder<Block, GeologicalDepositBlock> NATURAL_GAS_POCKET = BLOCKS.register(
        "natural_gas_pocket",
        () -> new GeologicalDepositBlock(
            GeologicalDepositBlock.DepositKind.NATURAL_GAS,
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.STONE)
                .requiresCorrectToolForDrops()
                .strength(2.5F, 2.5F)
                .sound(SoundType.TUFF)
        )
    );

    /** Subsurface chemical mineral & evaporite deposit (halite, sylvite, calcite, sulfur, pyrolusite, quartz). */
    public static final DeferredHolder<Block, GeologicalDepositBlock> MINERAL_EVAPORITE_DEPOSIT = BLOCKS.register(
        "mineral_evaporite_deposit",
        () -> new GeologicalDepositBlock(
            GeologicalDepositBlock.DepositKind.MINERAL_EVAPORITE,
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.QUARTZ)
                .requiresCorrectToolForDrops()
                .strength(2.8F, 3.0F)
                .sound(SoundType.CALCITE)
        )
    );

    /** Live physical liquid puddle on the ground (acid, alkali, cryogenic liquid N2, burning gasoline, etc.). */
    public static final DeferredHolder<Block, ChemicalPuddleBlock> CHEMICAL_PUDDLE = BLOCKS.register(
        "chemical_puddle",
        () -> new ChemicalPuddleBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.WATER)
                .noCollission()
                .replaceable()
                .noOcclusion()
                .strength(0.0F)
                .sound(SoundType.SLIME_BLOCK)
        )
    );

    /** Lazy 4x4x4 sub-voxel excavated rock block (carved cavities in stone/ore faces). */
    public static final DeferredHolder<Block, ExcavatedRockBlock> EXCAVATED_ROCK = BLOCKS.register(
        "excavated_rock",
        () -> new ExcavatedRockBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.STONE)
                .requiresCorrectToolForDrops()
                .strength(2.5F, 6.0F)
                .sound(SoundType.STONE)
                .noOcclusion()
        )
    );

    private ChemBlocks() {}

    public static void register(IEventBus eventBus) {
        BLOCKS.register(eventBus);
    }
}