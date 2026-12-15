package io.github.antonovichkorp.chemmod.content;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.antonovichkorp.chemmod.core.radiation.DecontaminationMethod;
import io.github.antonovichkorp.chemmod.core.radiation.RadiationDoseModel;
import io.github.antonovichkorp.chemmod.core.radiation.SurfaceContamination;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * Data component storing radioactive surface contamination on an ItemStack (plan 6.7).
 */
public record SurfaceContaminationContents(
    String nuclideId,
    double removableActivityBq,
    double fixedActivityBq
) {
    public static final Codec<SurfaceContaminationContents> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.STRING.fieldOf("nuclide_id").forGetter(SurfaceContaminationContents::nuclideId),
        Codec.DOUBLE.fieldOf("removable_activity_bq").forGetter(SurfaceContaminationContents::removableActivityBq),
        Codec.DOUBLE.optionalFieldOf("fixed_activity_bq", 0.0).forGetter(SurfaceContaminationContents::fixedActivityBq)
    ).apply(instance, SurfaceContaminationContents::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, SurfaceContaminationContents> STREAM_CODEC =
        StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, SurfaceContaminationContents::nuclideId,
            ByteBufCodecs.DOUBLE, SurfaceContaminationContents::removableActivityBq,
            ByteBufCodecs.DOUBLE, SurfaceContaminationContents::fixedActivityBq,
            SurfaceContaminationContents::new
        );

    public SurfaceContamination toCore() {
        return new SurfaceContamination(nuclideId, Math.max(0.0, removableActivityBq), Math.max(0.0, fixedActivityBq));
    }

    public static SurfaceContaminationContents fromCore(SurfaceContamination core) {
        return new SurfaceContaminationContents(
            core.getNuclideId(),
            core.getRemovableActivityBecquerel(),
            core.getFixedActivityBecquerel()
        );
    }

    public double totalActivityBq() {
        return toCore().getTotalActivityBecquerel();
    }

    public boolean isClean() {
        return toCore().isClean();
    }

    public double doseRateMicrosievertPerHour() {
        return toCore().doseRateMicrosievertPerHour(RadiationDoseModel.bundled());
    }

    public SurfaceContaminationContents decontaminate(DecontaminationMethod method) {
        return fromCore(toCore().decontaminate(method));
    }
}
