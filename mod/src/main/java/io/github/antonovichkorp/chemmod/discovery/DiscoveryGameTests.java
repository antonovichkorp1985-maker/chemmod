package io.github.antonovichkorp.chemmod.discovery;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.SubstanceContents;
import io.github.antonovichkorp.chemmod.core.discovery.DiscoveryRecord;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.time.Instant;

/** Headless discovery ledger & NBT codec verification. */
@GameTestHolder(ChemMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DiscoveryGameTests {
    private static final long AMOUNT = 1_000_000L;

    private DiscoveryGameTests() {}

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 20)
    public static void savedLedgerRoundTripPreservesFactsAndDoesNotDirtyOnReplay(GameTestHelper helper) {
        DiscoverySavedData isolated = DiscoverySavedData.load(new CompoundTag(), helper.getLevel().registryAccess());
        SubstanceContents ethanol = new SubstanceContents("CCO", AMOUNT, 1_000_000);
        Instant timestamp = Instant.parse("2026-10-09T10:11:12.345Z");
        isolated.recordSynthesis(ethanol.molecule(), "Первый исследователь", timestamp, "Пробный спирт");
        helper.assertTrue(isolated.isDirty(), "first record must mark the ledger dirty");
        DiscoverySavedData restored = roundTrip(helper, isolated);
        helper.assertTrue(!restored.isDirty(), "loading a ledger dirtied it");
        DiscoveryRecord record = restored.find(ethanol.canonicalKey());
        helper.assertTrue(record != null && record.getDiscoverer().equals("Первый исследователь")
            && record.getDiscoveredAt().equals(timestamp) && "Пробный спирт".equals(record.getTrivialName()),
            "saved discovery lost author, timestamp or optional name");
        DiscoveryRecord replay = restored.recordSynthesis(ethanol.molecule(), "Другой игрок",
            timestamp.plusSeconds(60), "Другое имя");
        helper.assertTrue(replay.equals(record) && restored.records().size() == 1 && !restored.isDirty(),
            "repeat synthesis overwrote the first record or dirtied the save");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 20)
    public static void incompatibleOrDuplicateLedgerDataIsRejectedInsteadOfErased(GameTestHelper helper) {
        CompoundTag future = new CompoundTag();
        future.putInt("schema_version", 999);
        assertRejected(helper, future);
        DiscoverySavedData isolated = DiscoverySavedData.load(new CompoundTag(), helper.getLevel().registryAccess());
        isolated.recordSynthesis(new SubstanceContents("O", 1, 1_000_000).molecule(),
            "CodecTest", Instant.EPOCH, null);
        CompoundTag duplicate = isolated.save(new CompoundTag(), helper.getLevel().registryAccess());
        var records = duplicate.getList("records", Tag.TAG_COMPOUND);
        records.add(records.getCompound(0).copy());
        assertRejected(helper, duplicate);
        helper.succeed();
    }

    private static void assertRejected(GameTestHelper helper, CompoundTag tag) {
        boolean rejected = false;
        try {
            DiscoverySavedData.load(tag, helper.getLevel().registryAccess());
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        helper.assertTrue(rejected, "invalid ledger silently loaded or discarded history");
    }

    private static DiscoverySavedData roundTrip(GameTestHelper helper, DiscoverySavedData ledger) {
        return DiscoverySavedData.load(ledger.save(new CompoundTag(), helper.getLevel().registryAccess()),
            helper.getLevel().registryAccess());
    }
}
