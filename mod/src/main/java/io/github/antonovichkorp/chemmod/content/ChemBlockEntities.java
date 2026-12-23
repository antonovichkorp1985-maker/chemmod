package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.ChemMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Registered persistent holders for canonical material state that cannot fit in a block state. */
public final class ChemBlockEntities {
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
        DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ChemMod.MOD_ID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CopperStorageBlockEntity>> COPPER_STORAGE_BLOCK =
        BLOCK_ENTITY_TYPES.register(
            "copper_storage_block",
            () -> BlockEntityType.Builder.of(
                CopperStorageBlockEntity::new,
                ChemBlocks.COPPER_BLOCK.get()
            ).build(null)
        );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LaboratoryHolderBlockEntity>> LABORATORY_HOLDER =
        BLOCK_ENTITY_TYPES.register("laboratory_holder", () -> BlockEntityType.Builder.of(
            LaboratoryHolderBlockEntity::new, ChemBlocks.LABORATORY_HOLDER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GasTankBlockEntity>> GAS_TANK =
        BLOCK_ENTITY_TYPES.register("gas_tank", () -> BlockEntityType.Builder.of(
            GasTankBlockEntity::new, ChemBlocks.GAS_TANK.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CableTerminalBlockEntity>> CABLE_TERMINAL =
        BLOCK_ENTITY_TYPES.register("cable_terminal", () -> BlockEntityType.Builder.of(
            CableTerminalBlockEntity::new,
            ChemBlocks.CABLE_TERMINAL_BARE.get(),
            ChemBlocks.CABLE_TERMINAL_INSULATED.get()
        ).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GalvanicBatteryBlockEntity>> GALVANIC_BATTERY =
        BLOCK_ENTITY_TYPES.register("galvanic_battery", () -> BlockEntityType.Builder.of(
            GalvanicBatteryBlockEntity::new, ChemBlocks.GALVANIC_BATTERY.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FePowerGatewayBlockEntity>> FE_POWER_GATEWAY =
        BLOCK_ENTITY_TYPES.register("fe_power_gateway", () -> BlockEntityType.Builder.of(
            FePowerGatewayBlockEntity::new).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DynamoGeneratorBlockEntity>> DYNAMO_GENERATOR =
        BLOCK_ENTITY_TYPES.register("dynamo_generator", () -> BlockEntityType.Builder.of(
            DynamoGeneratorBlockEntity::new, ChemBlocks.DYNAMO_GENERATOR.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ElectricHeaterBlockEntity>> ELECTRIC_HEATER =
        BLOCK_ENTITY_TYPES.register("electric_heater", () -> BlockEntityType.Builder.of(
            ElectricHeaterBlockEntity::new, ChemBlocks.ELECTRIC_HEATER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GasSensorBlockEntity>> GAS_SENSOR =
        BLOCK_ENTITY_TYPES.register("gas_sensor", () -> BlockEntityType.Builder.of(
            GasSensorBlockEntity::new, ChemBlocks.GAS_SENSOR.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ThermoSensorBlockEntity>> THERMO_SENSOR =
        BLOCK_ENTITY_TYPES.register("thermo_sensor", () -> BlockEntityType.Builder.of(
            ThermoSensorBlockEntity::new, ChemBlocks.THERMO_SENSOR.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RelayContactorBlockEntity>> RELAY_CONTACTOR =
        BLOCK_ENTITY_TYPES.register("relay_contactor", () -> BlockEntityType.Builder.of(
            RelayContactorBlockEntity::new, ChemBlocks.RELAY_CONTACTOR.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ElectricValveBlockEntity>> ELECTRIC_VALVE =
        BLOCK_ENTITY_TYPES.register("electric_valve", () -> BlockEntityType.Builder.of(
            ElectricValveBlockEntity::new, ChemBlocks.ELECTRIC_VALVE.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ShieldedCableTerminalBlockEntity>> SHIELDED_CABLE_TERMINAL =
        BLOCK_ENTITY_TYPES.register("shielded_cable_terminal", () -> BlockEntityType.Builder.of(
            ShieldedCableTerminalBlockEntity::new, ChemBlocks.SHIELDED_CABLE_TERMINAL.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TelemetryChannelBlockEntity>> TELEMETRY_CHANNEL =
        BLOCK_ENTITY_TYPES.register("telemetry_channel", () -> BlockEntityType.Builder.of(
            TelemetryChannelBlockEntity::new, ChemBlocks.TELEMETRY_CHANNEL.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PlcControllerBlockEntity>> PLC_CONTROLLER =
        BLOCK_ENTITY_TYPES.register("plc_controller", () -> BlockEntityType.Builder.of(
            PlcControllerBlockEntity::new, ChemBlocks.PLC_CONTROLLER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ReflowOvenBlockEntity>> REFLOW_OVEN =
        BLOCK_ENTITY_TYPES.register("reflow_oven", () -> BlockEntityType.Builder.of(
            ReflowOvenBlockEntity::new, ChemBlocks.REFLOW_OVEN.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<io.github.antonovichkorp.chemmod.integration.create.ScrubberBlockEntity>> SCRUBBER =
        BLOCK_ENTITY_TYPES.register("scrubber", () -> BlockEntityType.Builder.of(
            io.github.antonovichkorp.chemmod.integration.create.ScrubberBlockEntity::new, ChemBlocks.SCRUBBER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WireTraceBlockEntity>> WIRE_TRACE =
        BLOCK_ENTITY_TYPES.register("wire_trace", () -> BlockEntityType.Builder.of(
            WireTraceBlockEntity::new, ChemBlocks.WIRE_TRACE.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ChemicalPuddleBlockEntity>> CHEMICAL_PUDDLE =
        BLOCK_ENTITY_TYPES.register("chemical_puddle", () -> BlockEntityType.Builder.of(
            ChemicalPuddleBlockEntity::new, ChemBlocks.CHEMICAL_PUDDLE.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ExcavatedRockBlockEntity>> EXCAVATED_ROCK =
        BLOCK_ENTITY_TYPES.register("excavated_rock", () -> BlockEntityType.Builder.of(
            ExcavatedRockBlockEntity::new, ChemBlocks.EXCAVATED_ROCK.get()).build(null));

    private ChemBlockEntities() {}

    public static void register(IEventBus eventBus) {
        BLOCK_ENTITY_TYPES.register(eventBus);
    }
}
