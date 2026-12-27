package dev.kizuna.meridian.brewing.fabric;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kizuna.meridian.brewing.fabric.alchemy.HumanPillGrowth;
import dev.kizuna.meridian.brewing.fabric.alchemy.PillRecipeJson;
import dev.kizuna.meridian.brewing.fabric.alchemy.PillRecipes;
import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.BrewUse;
import dev.kizuna.meridian.brewing.server.alchemy.PillBoon;
import dev.kizuna.meridian.brewing.server.alchemy.PillDose;
import dev.kizuna.meridian.brewing.server.alchemy.PillEffect;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.TissueFatigueIncrease;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import dev.kizuna.meridian.vanilla.fabric.VanillaDamageFabric;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.TagValueOutput;

/** 疗伤解毒丹：每种药性从真实服丹入口进来，和没服丹的人对照，核对效果、不叠加、吃不得时留在手里。 */
public final class PillBoonGameTest {
    private static final double TOLERANCE = 1e-6;
    private static final int THREE_SECONDS = 62;
    private static final int LONG_TIMEOUT = 1_000;
    private static final int QI_FINISHED = 830;
    private static final int FULL_FOOD = 20;
    private static final float EXHAUSTION = 1;

    @GameTest
    public void breathPillSlowsOxygenLossUntilItWearsOff(GameTestHelper context) {
        ServerPlayer player = BrewingTestPlayers.create(context);
        eat(context, player, "biqi");
        PillEffect.OxygenBonus effect = effect(context, "biqi", PillEffect.OxygenBonus.class);
        closeTo(context, player.getAttributeValue(Attributes.OXYGEN_BONUS), effect.bonus(), "闭气丹的氧气加成");
        // 再服只重新计时，不叠倍数。
        eat(context, player, "biqi");
        closeTo(context, player.getAttributeValue(Attributes.OXYGEN_BONUS), effect.bonus(), "闭气丹连服叠了倍数");
        context.assertTrue(player.getEffect(PillBoons.status(PillBoon.BREATH)).getDuration()
                <= effect.seconds() * 20, "闭气丹连服叠了时长");
        new ItemStack(Items.MILK_BUCKET).finishUsingItem(context.getLevel(), player);
        closeTo(context, player.getAttributeValue(Attributes.OXYGEN_BONUS), 0, "药性没了加成还在");
        finish(context, player);
    }

    @GameTest
    public void antidoteCuresAndThenKeepsPoisonOut(GameTestHelper context) {
        ServerPlayer player = BrewingTestPlayers.create(context);
        player.addEffect(new MobEffectInstance(MobEffects.POISON, 600));
        player.addEffect(new MobEffectInstance(MobEffects.HUNGER, 600));
        eat(context, player, "jiedu");
        context.assertFalse(player.hasEffect(MobEffects.POISON) || player.hasEffect(MobEffects.HUNGER), "解毒丹没解掉");
        player.addEffect(new MobEffectInstance(MobEffects.POISON, 600));
        context.assertFalse(player.hasEffect(MobEffects.POISON), "防护期内又中了毒");
        player.addEffect(new MobEffectInstance(MobEffects.WITHER, 600));
        context.assertTrue(player.hasEffect(MobEffects.WITHER), "解毒丹不该拦凋零");
        player.removeEffect(PillBoons.status(PillBoon.WARD));
        player.addEffect(new MobEffectInstance(MobEffects.POISON, 600));
        context.assertTrue(player.hasEffect(MobEffects.POISON), "药性没了还拦着毒");
        finish(context, player);
    }

    @GameTest
    public void fastingPillFeedsAndHalvesOnlyActiveHunger(GameTestHelper context) {
        ServerPlayer player = BrewingTestPlayers.create(context);
        player.getFoodData().setFoodLevel(10);
        player.getFoodData().setSaturation(0);
        eat(context, player, "bigu");
        PillEffect.Food food = effect(context, "bigu", PillEffect.Food.class);
        context.assertTrue(player.getFoodData().getFoodLevel() == 10 + food.food(), "辟谷丹没垫够饱食度");
        closeTo(context, player.getFoodData().getSaturationLevel(), food.saturation(), "辟谷丹的饱和度");
        double before = exhaustion(player);
        player.causeFoodExhaustion(EXHAUSTION);
        closeTo(context, exhaustion(player) - before,
                effect(context, "bigu", PillEffect.HungerRate.class).multiplier() * EXHAUSTION, "跑动的饥饿消耗");
        before = exhaustion(player);
        player.getFoodData().addExhaustion(EXHAUSTION);
        closeTo(context, exhaustion(player) - before, EXHAUSTION, "自然回血付的饥饿不该减");
        finish(context, player);
    }

    @GameTest(maxTicks = 200)
    public void staunchingPillSpeedsNaturalHealing(GameTestHelper context) {
        ServerPlayer treated = BrewingTestPlayers.create(context);
        ServerPlayer plain = BrewingTestPlayers.create(context);
        eat(context, treated, "zhixue");
        double multiplier = effect(context, "zhixue", PillEffect.NaturalHealing.class).multiplier();
        var body = BrewingTestPlayers.body(treated);
        var given = PillBoons.healingMultipliers(treated, body);
        context.assertTrue(given.size() == body.getStructure().getPartsCount()
                && given.values().stream().allMatch(value -> value == multiplier), "止血丹没管到每个部位：" + given);
        context.assertTrue(PillBoons.healingMultipliers(plain, body).isEmpty(), "没服丹的也加快了");
        double[] hurt = new double[2];
        List<ServerPlayer> players = List.of(treated, plain);
        for (int index = 0; index < hurt.length; index++) {
            ServerPlayer player = players.get(index);
            hit(player);
            player.getFoodData().setFoodLevel(FULL_FOOD);
            player.getFoodData().setSaturation(FULL_FOOD);
            hurt[index] = chest(player);
        }
        context.runAfterDelay(100, () -> {
            double fast = chest(treated) - hurt[0];
            double slow = chest(plain) - hurt[1];
            context.assertTrue(slow > 0 && fast > slow * 1.2, "止血丹没加快回血：" + fast + " 对 " + slow);
            BrewingTestPlayers.close(plain);
            finish(context, treated);
        });
    }

    @GameTest(maxTicks = 200)
    public void fatiguePillsRelieveOnlyTheirOwnTargets(GameTestHelper context) {
        ServerPlayer limbs = BrewingTestPlayers.create(context);
        ServerPlayer mind = BrewingTestPlayers.create(context);
        String muscle = BrewingTestPlayers.body(limbs).getStructure().getTissuesList().stream()
                .filter(tissue -> tissue.getKind().equals("human:muscle") && tissue.getFatigueCapacity() > 0
                        && tissue.getId().contains("gastrocnemius")).findFirst().orElseThrow().getId();
        String attention = "attention_network";
        for (ServerPlayer player : List.of(limbs, mind)) {
            tire(player, muscle);
            tire(player, attention);
        }
        eat(context, limbs, "xiaofa");
        eat(context, mind, "xingshen");
        context.runAfterDelay(THREE_SECONDS, () -> {
            // 两人受的累、歇的时间一样，差的只有各自那颗丹。
            context.assertTrue(fatigue(limbs, muscle) < fatigue(mind, muscle) * 0.985, "消乏丹没多退肌肉疲劳");
            context.assertTrue(fatigue(mind, attention) < fatigue(limbs, attention) * 0.985, "醒神丹没多退精力疲劳");
            BrewingTestPlayers.close(mind);
            finish(context, limbs);
        });
    }

    @GameTest(maxTicks = LONG_TIMEOUT)
    public void qiPillFillsOpenMeridiansWithExactlyItsAmount(GameTestHelper context) {
        ServerPlayer opened = BrewingTestPlayers.create(context);
        ServerPlayer control = BrewingTestPlayers.create(context);
        ServerPlayer closed = BrewingTestPlayers.create(context);
        ServerPlayer untouched = BrewingTestPlayers.create(context);
        BrewingTestPlayers.setQi(opened, 0.5);
        BrewingTestPlayers.setQi(control, 0.5);
        double start = qi(opened) - qi(control);
        double nothing = qi(closed) - qi(untouched);
        eat(context, opened, "huiyuan");
        eat(context, closed, "huiyuan");
        double amount = effect(context, "huiyuan", PillEffect.QiRestore.class).amount();
        context.runAfterDelay(QI_FINISHED, () -> {
            double gained = qi(opened) - qi(control) - start;
            context.assertTrue(Math.abs(gained - amount) < 0.05, "回元丹该补 " + amount + "，实际 " + gained);
            // 没打通的人自己也会慢慢回一点，和没服丹的人比才看得出丹有没有补进去。
            double leaked = qi(closed) - qi(untouched) - nothing;
            context.assertTrue(Math.abs(leaked) < 0.05, "没打通经脉也补进了真元：" + leaked);
            BrewingTestPlayers.close(control);
            BrewingTestPlayers.close(untouched);
            BrewingTestPlayers.close(closed);
            finish(context, opened);
        });
    }

    @GameTest(maxTicks = 200)
    public void bruisePillMendsTissuesButNotThePart(GameTestHelper context) {
        ServerPlayer treated = BrewingTestPlayers.create(context);
        ServerPlayer plain = BrewingTestPlayers.create(context);
        PillEffect.TissueHealing effect = effect(context, "huayu", PillEffect.TissueHealing.class);
        for (ServerPlayer player : List.of(treated, plain)) {
            hit(player);
            // 饿着就没有自然回血，部位血量只会因丹药变。
            player.getFoodData().setFoodLevel(1);
            player.getFoodData().setSaturation(0);
        }
        double part = chest(treated);
        double before = tissues(treated, effect);
        double plainBefore = tissues(plain, effect);
        eat(context, treated, "huayu");
        context.runAfterDelay(THREE_SECONDS, () -> {
            double mended = tissues(treated, effect) - before;
            double alone = tissues(plain, effect) - plainBefore;
            context.assertTrue(mended > alone + TOLERANCE, "化瘀丹没修组织：" + mended + " 对 " + alone);
            closeTo(context, chest(treated), part, "化瘀丹不该回部位血量");
            BrewingTestPlayers.close(plain);
            finish(context, treated);
        });
    }

    @GameTest
    public void clarifyingPillLowersToxinAndCannotBeRepeated(GameTestHelper context) {
        ServerPlayer player = BrewingTestPlayers.create(context);
        ItemStack two = PillItem.create("qingzhuo", BrewQuality.COMMON, 2);
        context.assertTrue(two.finishUsingItem(context.getLevel(), player).getCount() == 2, "没有丹毒也吃了清浊丹");
        for (int bottle = 0; bottle < 3; bottle++) {
            BrewingRuntime.consume(context.getLevel(), player,
                    BrewItemStacks.create(BrewKind.METAL_ELIXIR, BrewQuality.FINE, BrewUse.DRINK));
        }
        var toxin = BrewingEffects.status(BrewKind.METAL_ELIXIR);
        int remaining = player.getEffect(toxin).getDuration();
        List<Double> heavy = modifiers(player);
        context.assertTrue(two.finishUsingItem(context.getLevel(), player).getCount() == 1, "清浊丹没吃下去");
        context.assertTrue(BrewElixirs.level(player, toxin) == 2, "三级肺燥该降到二级");
        context.assertTrue(player.getEffect(toxin).getDuration() == remaining, "降级不该改剩余时间");
        context.assertTrue(!heavy.isEmpty() && modifiers(player).size() == heavy.size()
                && !modifiers(player).equals(heavy), "肺上的修正没跟着变：" + heavy);
        context.assertTrue(BrewElixirs.level(player, BrewingEffects.status(BrewKind.WATER_ELIXIR)) == 0,
                "清浊丹自己留了丹毒");
        new ItemStack(Items.MILK_BUCKET).finishUsingItem(context.getLevel(), player);
        context.assertTrue(player.hasEffect(PillBoons.status(PillBoon.CLARITY)), "牛奶解掉了清浊的药性");
        context.assertTrue(two.finishUsingItem(context.getLevel(), player).getCount() == 1, "药性没散又吃了一颗");
        context.assertTrue(BrewElixirs.level(player, toxin) == 2, "没吃下去却降了丹毒");
        finish(context, player);
    }

    @GameTest
    public void toxinShortensLastingEffectsAndFullToxinGivesNone(GameTestHelper context) {
        ServerPlayer player = BrewingTestPlayers.create(context);
        PillEffect.NaturalHealing effect = effect(context, "zhixue", PillEffect.NaturalHealing.class);
        var status = PillBoons.status(PillBoon.STAUNCH);
        eat(context, player, "zhixue");
        context.assertTrue(player.getEffect(status).getDuration() == effect.seconds() * 20, "第一颗时长不足");
        player.removeEffect(status);
        eat(context, player, "zhixue");
        double factor = BrewElixirs.settings().toxinFactor(1);
        context.assertTrue(player.getEffect(status).getDuration() == Math.round(effect.seconds() * factor) * 20,
                "带丹毒再服没按折数减时长");
        eat(context, player, "zhixue");
        player.removeEffect(status);
        eat(context, player, "zhixue");
        context.assertFalse(player.hasEffect(status), "丹毒到顶还有药效");
        finish(context, player);
    }

    @GameTest
    public void twoFormulasOfOnePillShareOneCap(GameTestHelper context) {
        // 同一种丹的另一张丹方：两张轮着吃，加起来仍只有一份上限。
        ServerPlayer player = BrewingTestPlayers.create(context);
        PillRecipe original = recipe(context, "tiebi");
        JsonObject json = file("tiebi");
        json.remove("growth");
        json.remove("toxin");
        json.addProperty("pill", "tiebi");
        PillRecipe other = PillRecipeJson.parseAlternative("tiebi_test", json, original);
        BodySnapshot body = BrewingTestPlayers.body(player);
        double total = 0;
        for (int dose = 0; dose < 40; dose++) {
            var activity = BodyActivity.newBuilder();
            total += PillDose.take(dose % 2 == 0 ? original : other, body, activity, HumanPillGrowth.INSTANCE, 1)
                    .getFirst().granted();
            body = body.toBuilder().putAllAddonProgress(activity.getProgressMap()).build();
        }
        closeTo(context, total, original.growth().getFirst().recipeCap(), "两张丹方合计");
        finish(context, player);
    }

    private static void eat(GameTestHelper context, ServerPlayer player, String id) {
        context.assertTrue(PillEating.eat(player, PillItem.create(id, BrewQuality.COMMON, 1)), id + " 没吃下去");
    }

    private static <T extends PillEffect> T effect(GameTestHelper context, String id, Class<T> type) {
        return recipe(context, id).effect(type).orElseThrow();
    }

    private static PillRecipe recipe(GameTestHelper context, String id) {
        return PillRecipes.find(context.getLevel().getServer(), id).orElseThrow();
    }

    private static JsonObject file(String id) {
        String path = "/data/meridian_brewing/pill_recipe/" + id + ".json";
        try (Reader reader = new InputStreamReader(PillTexts.class.getResourceAsStream(path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException failure) {
            throw new IllegalStateException("读不了丹方 " + path, failure);
        }
    }

    private static void hit(ServerPlayer player) {
        VanillaDamageFabric.damageDirect(new VanillaDamageFabric.DirectDamage(player,
                player.level().damageSources().onFire(), "chest", 8)).orElseThrow();
    }

    private static void tire(ServerPlayer player, String tissue) {
        var binding = BrewBodyHost.observe(player).found().orElseThrow();
        double capacity = binding.body().getStructure().getTissuesList().stream()
                .filter(item -> item.getId().equals(tissue)).findFirst().orElseThrow().getFatigueCapacity();
        BrewBodyHost.activity(binding, BodyActivity.newBuilder().addTissueFatigue(TissueFatigueIncrease.newBuilder()
                .setTissueId(tissue).setPoints(capacity / 2)).build());
    }

    private static double fatigue(ServerPlayer player, String tissue) {
        return BrewingTestPlayers.body(player).getTissueStatesList().stream()
                .filter(state -> state.getId().equals(tissue)).findFirst().orElseThrow().getFatigue();
    }

    private static double chest(ServerPlayer player) {
        return BrewingTestPlayers.body(player).getPartStatesList().stream()
                .filter(part -> part.getId().equals("chest")).findFirst().orElseThrow().getHp();
    }

    private static double tissues(ServerPlayer player, PillEffect.TissueHealing effect) {
        BodySnapshot body = BrewingTestPlayers.body(player);
        var ids = body.getStructure().getTissuesList().stream()
                .filter(tissue -> effect.tissueKinds().contains(tissue.getKind())).map(tissue -> tissue.getId()).toList();
        return body.getTissueStatesList().stream().filter(state -> ids.contains(state.getId()))
                .mapToDouble(state -> state.getHp()).sum();
    }

    private static double qi(ServerPlayer player) {
        return BrewingTestPlayers.body(player).getMeridianStatesList().stream()
                .flatMap(state -> state.getLumenQi().getEntriesList().stream())
                .mapToDouble(entry -> entry.getAmount()).sum();
    }

    private static List<Double> modifiers(ServerPlayer player) {
        return BrewingTestPlayers.body(player).getModifiersList().stream()
                .map(modifier -> modifier.getIntakePeak()).toList();
    }

    private static double exhaustion(ServerPlayer player) {
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, player.registryAccess());
        player.getFoodData().addAdditionalSaveData(output);
        return output.buildResult().getFloatOr("foodExhaustionLevel", 0);
    }

    private static void closeTo(GameTestHelper context, double actual, double expected, String message) {
        context.assertTrue(Math.abs(actual - expected) < TOLERANCE,
                message + "：期望 " + expected + "，实际 " + actual);
    }

    private static void finish(GameTestHelper context, ServerPlayer player) {
        BrewingTestPlayers.close(player);
        context.succeed();
    }
}
