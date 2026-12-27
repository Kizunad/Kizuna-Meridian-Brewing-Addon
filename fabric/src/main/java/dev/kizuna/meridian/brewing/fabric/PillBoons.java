package dev.kizuna.meridian.brewing.fabric;

import com.mojang.serialization.Codec;
import dev.kizuna.meridian.brewing.fabric.alchemy.PillRecipes;
import dev.kizuna.meridian.brewing.server.BrewElixirIntake;
import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.alchemy.PillBoon;
import dev.kizuna.meridian.brewing.server.alchemy.PillBoonDoses;
import dev.kizuna.meridian.brewing.server.alchemy.PillEffect;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import dev.kizuna.meridian.healing.fabric.HealingTreatments;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import dev.kizuna.meridian.protocol.pb.HealthMessages.FatigueRelief;
import dev.kizuna.meridian.protocol.pb.HealthMessages.HealBody;
import dev.kizuna.meridian.protocol.pb.HealthMessages.RestoreFatigue;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.effect.ServerMobEffectEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * 服丹以后的药效：当场的立刻结清，管一段时间的挂一个状态效果，能看剩余时间，牛奶能解（清浊的药性除外），死了就没了。
 * 倒计时归原版状态效果；这份药性是哪种丹给的记在实体附件里，数值每次现从丹方取，数据包改了跟着变。
 */
final class PillBoons {
    private static final int TICKS_PER_SECOND = 20;
    private static final int FULL_FOOD = 20;
    private static final Identifier BREATH_MODIFIER =
            Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, PillBoon.BREATH.path());
    private static final Map<PillBoon, Holder.Reference<MobEffect>> STATUS = new EnumMap<>(PillBoon.class);
    /** 药性到给它的那种丹的编号。 */
    private static final AttachmentType<Map<String, String>> GIVEN_BY = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, "pill_boons"),
            builder -> builder.persistent(Codec.unboundedMap(Codec.STRING, Codec.STRING)));

    private PillBoons() {
        // 只有静态入口。
    }

    static void register() {
        for (PillBoon boon : PillBoon.values()) {
            STATUS.put(boon, Registry.registerForHolder(BuiltInRegistries.MOB_EFFECT,
                    Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, boon.path()), new PillBoonEffect(boon)));
        }
        ServerMobEffectEvents.ALLOW_ADD.register((effect, entity, context) -> !warded(entity, effect.getEffect()));
        HealingTreatments.register(new HealingTreatments.Treatment() {
            @Override
            public Map<String, Double> naturalMultipliers(LivingEntity entity, BodySnapshot body) {
                return healingMultipliers(entity, body);
            }

            @Override
            public Map<String, Integer> tierFloors(LivingEntity entity, BodySnapshot body) {
                return Map.of();
            }
        });
    }

    static Holder<MobEffect> status(PillBoon boon) {
        return STATUS.get(boon);
    }

    /** 这颗丹此刻吃不得的原因（动作栏文案的键尾）；吃得就是空。 */
    static Optional<String> refusal(ServerPlayer player, PillRecipe recipe) {
        if (recipe.effect(PillEffect.ClearPillToxin.class).isEmpty()) {
            return Optional.empty();
        }
        if (player.hasEffect(status(PillBoon.CLARITY))) {
            return Optional.of("cooling");
        }
        for (BrewKind kind : BrewKind.elixirKinds()) {
            if (player.hasEffect(BrewingEffects.status(kind))) {
                return Optional.empty();
            }
        }
        return Optional.of("no_toxin");
    }

    /** 服下一颗：{@code factor} 是丹毒折数，管一段时间的折时长，当场的折量；0 就什么都不给。 */
    static void take(ServerPlayer player, PillRecipe recipe, double factor) {
        if (factor <= 0) {
            return;
        }
        for (PillEffect effect : recipe.effects()) {
            switch (effect) {
                case PillEffect.Food food -> eat(player, food, factor);
                case PillEffect.CureAndWard ward -> {
                    // 解毒不打折，只折后面防护的时间。
                    ward.effects().forEach(id -> holder(id).ifPresent(player::removeEffect));
                    start(player, recipe, effect, factor);
                }
                case PillEffect.ClearPillToxin clear -> {
                    lowerToxins(player, clear.levels());
                    start(player, recipe, effect, 1);
                }
                default -> start(player, recipe, effect, factor);
            }
        }
    }

    private static void eat(ServerPlayer player, PillEffect.Food effect, double factor) {
        // 饱和度照原版不超过饱食度；eat(int, float) 收的是系数不是点数，所以分开设。
        var food = player.getFoodData();
        int level = Math.min(FULL_FOOD, food.getFoodLevel() + (int) Math.round(effect.food() * factor));
        food.setFoodLevel(level);
        food.setSaturation((float) Math.min(level, food.getSaturationLevel() + effect.saturation() * factor));
    }

    private static void lowerToxins(ServerPlayer player, int levels) {
        // 先摘再按剩余时间挂低一档，走的是丹毒升级同一条路，肺燥挂在身体上的修正才会跟着变。
        for (BrewKind kind : BrewKind.elixirKinds()) {
            Holder<MobEffect> toxin = BrewingEffects.status(kind);
            MobEffectInstance active = player.getEffect(toxin);
            if (active == null) {
                continue;
            }
            int remaining = active.getDuration();
            int amplifier = active.getAmplifier() - levels;
            player.removeEffect(toxin);
            if (amplifier >= 0) {
                player.addEffect(new MobEffectInstance(toxin, remaining, amplifier, false /* ambient */,
                        false /* showParticles */, true /* showIcon */));
            }
        }
    }

    private static void start(ServerPlayer player, PillRecipe recipe, PillEffect effect, double factor) {
        // 再服是重新计时，不叠时长；打了折的那一颗不会把身上还剩得更久的药性缩短。
        PillBoon boon = effect.boon().orElseThrow();
        Holder<MobEffect> status = status(boon);
        MobEffectInstance active = player.getEffect(status);
        int ticks = Math.max(active == null ? 0 : active.getDuration(),
                (int) Math.round(effect.seconds() * factor) * TICKS_PER_SECOND);
        var given = new HashMap<>(player.getAttachedOrElse(GIVEN_BY, Map.of()));
        given.put(boon.path(), recipe.pill());
        player.setAttached(GIVEN_BY, Map.copyOf(given));
        player.removeEffect(status);
        player.addEffect(new MobEffectInstance(status, ticks, 0, false /* ambient */, false /* showParticles */,
                true /* showIcon */));
    }

    /** 身上这份药性此刻的数值；没有这份药性、不在服务端、丹方已不在都是空。指令直接挂的按第一种有它的丹算。 */
    private static <T extends PillEffect> Optional<T> active(LivingEntity entity, PillBoon boon, Class<T> type) {
        if (!(entity.level() instanceof ServerLevel level) || !entity.hasEffect(status(boon))) {
            return Optional.empty();
        }
        Map<String, PillRecipe> recipes = PillRecipes.all(level.getServer());
        PillRecipe source = recipes.get(entity.getAttachedOrElse(GIVEN_BY, Map.of()).getOrDefault(boon.path(), ""));
        Optional<T> own = source == null ? Optional.empty() : of(source, boon, type);
        return own.or(() -> PillOrder.sort(recipes.keySet()).stream()
                .flatMap(id -> of(recipes.get(id), boon, type).stream()).findFirst());
    }

    private static <T extends PillEffect> Optional<T> of(PillRecipe recipe, PillBoon boon, Class<T> type) {
        return recipe.effect(type).filter(effect -> effect.boon().filter(boon::equals).isPresent());
    }

    private static boolean warded(LivingEntity entity, Holder<MobEffect> incoming) {
        return active(entity, PillBoon.WARD, PillEffect.CureAndWard.class).filter(ward -> ward.effects().stream()
                .anyMatch(id -> incoming.is(Identifier.parse(id)))).isPresent();
    }

    static Map<String, Double> healingMultipliers(LivingEntity entity, BodySnapshot body) {
        // 每个部位都给同一个倍数，和绷带、金疮药连乘；接骨中的那处医疗附属给 0，乘完还是 0。
        var healing = active(entity, PillBoon.STAUNCH, PillEffect.NaturalHealing.class);
        if (healing.isEmpty()) {
            return Map.of();
        }
        var multipliers = new HashMap<String, Double>();
        body.getStructure().getPartsList().forEach(part -> multipliers.put(part.getId(), healing.get().multiplier()));
        return multipliers;
    }

    /** 走跑跳打的饥饿消耗乘几倍；没有辟谷的药性是 1。 */
    static double hungerMultiplier(LivingEntity entity) {
        return active(entity, PillBoon.FASTING, PillEffect.HungerRate.class)
                .map(PillEffect.HungerRate::multiplier).orElse(1.0);
    }

    /** 药性挂上时把水下氧气加成写进原版属性；属性随玩家存档，读档不用重挂。 */
    static void breathe(LivingEntity entity) {
        active(entity, PillBoon.BREATH, PillEffect.OxygenBonus.class).ifPresent(effect -> {
            var oxygen = entity.getAttribute(Attributes.OXYGEN_BONUS);
            if (oxygen != null) {
                oxygen.removeModifier(BREATH_MODIFIER);
                oxygen.addPermanentModifier(new AttributeModifier(BREATH_MODIFIER, effect.bonus(),
                        AttributeModifier.Operation.ADD_VALUE));
            }
        });
    }

    static void stopBreathing(AttributeMap attributes) {
        var oxygen = attributes.getInstance(Attributes.OXYGEN_BONUS);
        if (oxygen != null) {
            oxygen.removeModifier(BREATH_MODIFIER);
        }
    }

    /** 每秒一次：退疲劳、修组织、补真元。宿主暂停或已经死了的这一秒跳过。 */
    static void tick(LivingEntity entity, PillBoon boon) {
        var found = BrewBodyHost.observe(entity).found()
                .filter(binding -> !binding.body().getVitality().getDead());
        if (found.isEmpty()) {
            return;
        }
        BrewBodyHost.Binding binding = found.get();
        switch (boon) {
            case VIGOR, LUCIDITY -> active(entity, boon, PillEffect.FatigueRecovery.class)
                    .ifPresent(effect -> relieve(binding, PillBoonDoses.fatigue(binding.body(), effect, 1)));
            case MENDING -> active(entity, boon, PillEffect.TissueHealing.class)
                    .ifPresent(effect -> mend(binding, PillBoonDoses.tissues(binding.body(), effect, 1)));
            case QI_RETURN -> active(entity, boon, PillEffect.QiRestore.class).ifPresent(effect -> {
                var intake = BrewElixirIntake.plan(binding.body(), effect.attribute(),
                        effect.amount() / effect.seconds());
                if (intake.credited() > 0) {
                    BrewBodyHost.activity(binding, intake.activity());
                }
            });
            default -> { }
        }
    }

    private static void relieve(BrewBodyHost.Binding binding, List<FatigueRelief> doses) {
        // 一条命令最多 32 个目标，分几条交；每条接着上一条的修订。
        BrewBodyHost.Binding current = binding;
        for (int from = 0; from < doses.size(); from += PillBoonDoses.MAX_FATIGUE_DOSES) {
            current = BrewBodyHost.relieve(current, RestoreFatigue.newBuilder().setSourceId(BrewBodyHost.SOURCE)
                    .addAllDoses(doses.subList(from, Math.min(doses.size(), from + PillBoonDoses.MAX_FATIGUE_DOSES)))
                    .build());
        }
    }

    private static void mend(BrewBodyHost.Binding binding, HealBody healing) {
        if (healing.getDosesCount() > 0) {
            BrewBodyHost.heal(binding, healing);
        }
    }

    private static Optional<Holder.Reference<MobEffect>> holder(String id) {
        // 数据包写了没有的状态效果就当没这一条。
        return BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(id));
    }
}
