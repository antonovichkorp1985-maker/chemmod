package io.github.antonovichkorp.chemmod.world;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.content.ChemComponents;
import io.github.antonovichkorp.chemmod.content.ChemItems;
import io.github.antonovichkorp.chemmod.content.SubstanceContents;
import io.github.antonovichkorp.chemmod.core.physics.BiologyAndVirologyEngine;
import io.github.antonovichkorp.chemmod.core.physics.FoodNutritionProfile;
import io.github.antonovichkorp.chemmod.core.physics.InfectionState;
import io.github.antonovichkorp.chemmod.core.physics.LimbInjuryGrade;
import io.github.antonovichkorp.chemmod.core.physics.NeuromuscularSpasmState;
import io.github.antonovichkorp.chemmod.core.physics.NutritionAndGeneticsEngine;
import io.github.antonovichkorp.chemmod.core.physics.PathogenClass;
import io.github.antonovichkorp.chemmod.core.physics.SterilizationResult;
import io.github.antonovichkorp.chemmod.core.physics.TraumaAndBiomechanicsEngine;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.network.PlayerBiologyStatePayload;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/**
 * Live world physiology, microbiology, nutrition, and musculoskeletal trauma handler.
 *
 * Connects core first-principles engines directly to the living player:
 *  - BiologyAndVirologyEngine: viral/bacterial/tetanus-spore infections, adaptive immunity, disinfection;
 *  - NutritionAndGeneticsEngine: live Vitamin C/D/Fe tracking, sunlight Vit-D, scurvy/rickets/anemia, spoilage;
 *  - TraumaAndBiomechanicsEngine: leg/arm/spine sprains & fractures, hand tremor, tetanus opisthotonus arching.
 */
@EventBusSubscriber(modid = ChemMod.MOD_ID)
public final class PlayerBiologyEvents {
    private static final ResourceLocation LEG_INJURY_MOD_ID =
        ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "leg_injury_speed");
    private static final ResourceLocation ARM_INJURY_MOD_ID =
        ResourceLocation.fromNamespaceAndPath(ChemMod.MOD_ID, "arm_injury_attack_speed");

    private PlayerBiologyEvents() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % 20 != 0) return;

        PlayerBiologyAttachment bio = player.getData(ChemAttachments.PLAYER_BIOLOGY.get());
        boolean survival = !player.isCreative() && !player.isSpectator();

        // 1. Sunlight Vitamin D synthesis & gentle metabolic depletion (survival only)
        if (survival) {
            boolean sunlit = player.level().isDay() && player.level().canSeeSky(player.blockPosition());
            double dD = sunlit ? 0.0012 : -0.00014;
            bio.addVitamins(-0.00016, dD, -0.00014);
        }

        // 2. Healing of sprained / fractured limbs (2x faster while resting/sneaking)
        boolean resting = player.isCrouching() || player.getDeltaMovement().horizontalDistanceSqr() < 0.001;
        bio.tickHealing(20, resting);

        // 3. Infection & adaptive immunity step (1 second = 1/3600 h, accelerated 24x to match MC day scale)
        InfectionState currentInf = bio.infectionState();
        if (currentInf != null) {
            var dietEval = NutritionAndGeneticsEngine.evaluateFoodAndDiet(
                new FoodNutritionProfile(50.0, 25.0, 25.0, bio.vitaminC(), bio.vitaminD(), bio.iron(), 0.0),
                bio.vitaminC(), bio.vitaminD(), bio.iron()
            );
            double dtHours = (20.0 / 20.0) * (24.0 / 3600.0); // ~0.0067 game-hours per real second
            InfectionState next = BiologyAndVirologyEngine.stepInfection(
                currentInf, dtHours, 0.24, 0.065 * dietEval.getImmuneBoostMultiplier()
            );
            bio.applyInfectionStep(next);

            if (survival && next.isSymptomatic()) {
                applySymptomaticEffects(player, next);
            }
        }

        // 4. Neuromuscular hand tremor & opisthotonus spinal arching (tetanus / arm / spine trauma)
        double tetanusLoad = (bio.activePathogen() == PathogenClass.BACTERIAL_SPORE) ? bio.pathogenLoad() : 0.0;
        NeuromuscularSpasmState neuro = TraumaAndBiomechanicsEngine.evaluateNeuromuscularState(
            tetanusLoad, bio.spineGrade(), bio.armGrade(), player.tickCount * 0.05
        );

        // Sync tremor & spinal arching to client camera even in Creative so owner can inspect/test
        PacketDistributor.sendToPlayer(player, new PlayerBiologyStatePayload(
            (float) neuro.getHandTremorDegrees(),
            (float) neuro.getSpinalArchDegrees(),
            neuro.getActiveSpasm()
        ));

        // 5. Apply physical limb & rigidity movement/mining penalties (survival only)
        if (survival) {
            applyLimbModifiers(player, bio, neuro);
            if (neuro.getActiveSpasm() && player.tickCount % 60 == 0) {
                player.displayClientMessage(Component.literal(
                    "[Биология] Мышечный спазм (опистотонус / столбняк): тремор рук и изгиб позвоночника!"
                ).withStyle(ChatFormatting.RED), true);
            }
        } else {
            clearLimbModifiers(player);
        }
    }

    private static void applySymptomaticEffects(ServerPlayer player, InfectionState inf) {
        switch (inf.getPathogenClass()) {
            case VEGETATIVE_BACTERIA -> {
                player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 80, 0, true, false));
                player.addEffect(new MobEffectInstance(MobEffects.HUNGER, 80, 0, true, false));
            }
            case ENVELOPED_VIRUS, NON_ENVELOPED_VIRUS -> {
                player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 80, 0, true, false));
                if (inf.getPathogenLoad() > 0.65) {
                    player.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 80, 0, true, false));
                }
            }
            case BACTERIAL_SPORE -> {
                // Tetanus neurotoxin rigidity & weakness
                player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 80, 1, true, false));
            }
            case FUNGUS -> player.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 80, 0, true, false));
            case PRION -> {
                player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 80, 1, true, false));
                player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 80, 0, true, false));
            }
        }
    }

    private static void applyLimbModifiers(ServerPlayer player, PlayerBiologyAttachment bio, NeuromuscularSpasmState neuro) {
        // Leg & spinal rigidity speed modifier
        double speedMult = neuro.getRigiditySpeedMultiplier();
        if (bio.legGrade() == LimbInjuryGrade.FRACTURED) {
            speedMult *= 0.42;
            player.setSprinting(false);
        } else if (bio.legGrade() == LimbInjuryGrade.SPRAINED) {
            speedMult *= 0.75;
        }
        AttributeInstance moveAttr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (moveAttr != null) {
            moveAttr.removeModifier(LEG_INJURY_MOD_ID);
            if (speedMult < 0.99) {
                moveAttr.addTransientModifier(new AttributeModifier(
                    LEG_INJURY_MOD_ID, speedMult - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                ));
            }
        }

        // Arm sprain / fracture attack & mining penalty
        double armMult = switch (bio.armGrade()) {
            case FRACTURED -> 0.45;
            case SPRAINED -> 0.75;
            case HEALTHY -> 1.0;
        };
        AttributeInstance atkAttr = player.getAttribute(Attributes.ATTACK_SPEED);
        if (atkAttr != null) {
            atkAttr.removeModifier(ARM_INJURY_MOD_ID);
            if (armMult < 0.99) {
                atkAttr.addTransientModifier(new AttributeModifier(
                    ARM_INJURY_MOD_ID, armMult - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                ));
            }
        }
        if (bio.armGrade() == LimbInjuryGrade.FRACTURED) {
            player.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 60, 1, true, false));
        }

        // Vitamin deficiency effects (scurvy / anemia)
        if (bio.vitaminC() < 0.25 || bio.iron() < 0.25) {
            player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 60, 0, true, false));
        }
    }

    private static void clearLimbModifiers(ServerPlayer player) {
        AttributeInstance moveAttr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (moveAttr != null) moveAttr.removeModifier(LEG_INJURY_MOD_ID);
        AttributeInstance atkAttr = player.getAttribute(Attributes.ATTACK_SPEED);
        if (atkAttr != null) atkAttr.removeModifier(ARM_INJURY_MOD_ID);
    }

    @SubscribeEvent
    public static void onPlayerFall(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.isCreative() || player.isSpectator()) return;
        float dist = event.getDistance();
        if (dist < 3.5F) return;

        PlayerBiologyAttachment bio = player.getData(ChemAttachments.PLAYER_BIOLOGY.get());
        double totalMassKg = 75.0 + PlayerCarryWeightEvents.computeInventoryMassKg(player);
        var trauma = TraumaAndBiomechanicsEngine.evaluateFallImpact(dist, totalMassKg, bio.vitaminD(), 0.08);

        if (trauma.getLegInjury() != LimbInjuryGrade.HEALTHY) {
            bio.inflictLegInjury(trauma.getLegInjury());
            player.level().playSound(null, player.blockPosition(), SoundEvents.SKELETON_HURT, SoundSource.PLAYERS, 0.9F, 0.7F);
            String msg = trauma.getLegInjury() == LimbInjuryGrade.FRACTURED
                ? "[Травма] Перелом ноги! (F=%.0f Н) — избегайте бега и дайте кости срастись."
                : "[Травма] Растяжение связок ноги (F=%.0f Н) — скорость снижена.";
            player.sendSystemMessage(Component.literal(String.format(Locale.ROOT, msg, trauma.getPeakImpactForceNewtons()))
                .withStyle(trauma.getLegInjury() == LimbInjuryGrade.FRACTURED ? ChatFormatting.RED : ChatFormatting.YELLOW));
        }
        if (trauma.getSpineInjury() != LimbInjuryGrade.HEALTHY) {
            bio.inflictSpineInjury(trauma.getSpineInjury());
            player.sendSystemMessage(Component.literal(
                trauma.getSpineInjury() == LimbInjuryGrade.FRACTURED
                    ? "[Травма] Компрессионная травма позвоночника! Сильный спазм и скованность."
                    : "[Травма] Растяжение мышц спины и позвоночника."
            ).withStyle(ChatFormatting.DARK_RED));
        }
    }

    @SubscribeEvent
    public static void onPlayerDamaged(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.isCreative() || player.isSpectator()) return;
        float dmg = event.getNewDamage();
        if (dmg < 4.0F) return;

        PlayerBiologyAttachment bio = player.getData(ChemAttachments.PLAYER_BIOLOGY.get());
        LimbInjuryGrade armHit = TraumaAndBiomechanicsEngine.evaluateArmImpact(dmg, bio.vitaminD());
        if (armHit != LimbInjuryGrade.HEALTHY && player.getRandom().nextFloat() < 0.35F) {
            bio.inflictArmInjury(armHit);
            player.sendSystemMessage(Component.literal(
                armHit == LimbInjuryGrade.FRACTURED
                    ? "[Травма] Перелом руки — тремор кисти и резкое снижение скорости работы!"
                    : "[Травма] Растяжение запястья/руки — лёгкий тремор."
            ).withStyle(armHit == LimbInjuryGrade.FRACTURED ? ChatFormatting.RED : ChatFormatting.YELLOW));
        }

        // Deep puncture/combat wound risk of clostridial spore (tetanus) contamination
        if (dmg >= 5.0F && bio.activePathogen() == null && player.getRandom().nextFloat() < 0.12F) {
            bio.setInfection(PathogenClass.BACTERIAL_SPORE, 0.08);
            player.sendSystemMessage(Component.literal(
                "[Биология] Глубокая рана загрязнена спорами (риск столбняка) — обработайте антисептиком (Shift+ПКМ пробиркой со спиртом/H2O2)!"
            ).withStyle(ChatFormatting.GOLD));
        }
    }

    @SubscribeEvent
    public static void onFoodEaten(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack stack = event.getItem();
        FoodProperties food = stack.getFoodProperties(player);
        if (food == null) return;

        PlayerBiologyAttachment bio = player.getData(ChemAttachments.PLAYER_BIOLOGY.get());
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().toLowerCase(Locale.ROOT);

        double dC = (id.contains("apple") || id.contains("berry") || id.contains("melon") || id.contains("carrot")
            || id.contains("potato") || id.contains("beet") || id.contains("fruit") || id.contains("citrus")
            || id.contains("salad") || id.contains("veg")) ? 0.18 : 0.02;
        double dD = (id.contains("fish") || id.contains("cod") || id.contains("salmon") || id.contains("egg")
            || id.contains("milk") || id.contains("mushroom") || id.contains("cheese")) ? 0.16 : 0.02;
        double dFe = (id.contains("beef") || id.contains("pork") || id.contains("mutton") || id.contains("steak")
            || id.contains("meat") || id.contains("venison") || id.contains("chicken") || id.contains("bean")) ? 0.18 : 0.03;
        bio.addVitamins(dC, dD, dFe);

        // Raw/rotten food carries spoilage & bacterial infection risk
        boolean risky = id.contains("rotten") || id.contains("spider_eye")
            || (id.contains("raw") && !id.contains("straw"))
            || id.equals("chicken") || id.equals("porkchop") || id.equals("beef") || id.equals("mutton");
        if (risky && !player.isCreative()) {
            var assess = NutritionAndGeneticsEngine.evaluateFoodAndDiet(
                new FoodNutritionProfile(10.0, 20.0, 10.0, 0.1, 0.2, 0.5, id.contains("rotten") ? 0.9 : 0.55),
                bio.vitaminC(), bio.vitaminD(), bio.iron()
            );
            if (player.getRandom().nextDouble() < assess.getFoodPoisoningRisk()) {
                bio.setInfection(PathogenClass.VEGETATIVE_BACTERIA, 0.34);
                player.sendSystemMessage(Component.literal(
                    "[Биология] Пищевое отравление / бактериальная инфекция от сырой или испорченной пищи!"
                ).withStyle(ChatFormatting.YELLOW));
            }
        }
    }

    @SubscribeEvent
    public static void onDisinfectWithVial(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!player.isCrouching()) return;
        ItemStack stack = event.getItemStack();
        if (!stack.is(ChemItems.SUBSTANCE_VIAL.get())) return;
        SubstanceContents contents = stack.get(ChemComponents.SUBSTANCE.get());
        if (contents == null) return;

        PlayerBiologyAttachment bio = player.getData(ChemAttachments.PLAYER_BIOLOGY.get());
        PathogenClass pathogen = bio.activePathogen();
        if (pathogen == null) return;

        SterilizationResult res = BiologyAndVirologyEngine.evaluateChemicalDisinfection(pathogen, contents.molecule(), 5.0);
        if (res.getLogReduction() >= 1.0) {
            bio.reducePathogenLoad(res.getSurvivingFraction());
            player.sendSystemMessage(Component.literal(String.format(Locale.ROOT,
                "[Дезинфекция] %s (%s): снижение титра на %.1f log10 (остаток %.1f%%).",
                contents.molecule().formula(), res.getMechanism(), res.getLogReduction(), bio.pathogenLoad() * 100.0
            )).withStyle(ChatFormatting.GREEN));
            if (!player.isCreative()) {
                stack.remove(ChemComponents.SUBSTANCE.get());
            }
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.Clone event) {
        if (event.isWasDeath() && event.getEntity() instanceof ServerPlayer player) {
            player.getData(ChemAttachments.PLAYER_BIOLOGY.get()).resetOnRespawn();
            PacketDistributor.sendToPlayer(player, new PlayerBiologyStatePayload(0.0F, 0.0F, false));
        }
    }
}
