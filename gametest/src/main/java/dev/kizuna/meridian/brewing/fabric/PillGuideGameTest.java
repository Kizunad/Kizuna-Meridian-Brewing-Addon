package dev.kizuna.meridian.brewing.fabric;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kizuna.meridian.brewing.fabric.alchemy.HumanPillGrowth;
import dev.kizuna.meridian.brewing.fabric.alchemy.PillRecipes;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.HeatBand;
import dev.kizuna.meridian.brewing.server.IngredientBatch;
import dev.kizuna.meridian.brewing.server.TimingWindow;
import dev.kizuna.meridian.brewing.server.alchemy.PillDose;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.server.alchemy.PillGrowth;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import dev.kizuna.meridian.brewing.server.alchemy.PillSource;
import dev.kizuna.meridian.brewing.server.alchemy.PillStage;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.body.ItemBody;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

/** 图鉴「丹药」一节和包里每一种丹：写的数和吃到的一致、炼得成、有来路、中英文都齐。 */
public final class PillGuideGameTest {
    private static final double EPSILON = 1e-9;
    private static final int ENOUGH_DOSES = 40;
    private static final int LOOT_ROLLS = 400;
    private static final List<String> LANGUAGES = List.of("zh_cn", "en_us");

    @GameTest
    public void eatingToTheCapGivesWhatTheGuideSays(GameTestHelper context) {
        // 逐种丹：一颗给的量、一直吃到不再长的总量，都要能在图鉴那几句里找到同一个数。
        ServerPlayer player = BrewingTestPlayers.create(context);
        BodySnapshot fresh = BrewBodyHost.observe(player).found().orElseThrow().body();
        JsonObject chinese = language("zh_cn");
        for (String id : PillOrder.IDS) {
            PillRecipe recipe = recipe(context, id);
            String text = String.join("\n", PillTexts.effects(recipe).stream().map(line -> say(line, chinese)).toList());
            double[] totals = new double[recipe.growth().size()];
            BodySnapshot body = fresh;
            for (int dose = 0; dose < ENOUGH_DOSES; dose++) {
                var activity = BodyActivity.newBuilder();
                List<PillDose.Granted> given = PillDose.take(recipe, body, activity, HumanPillGrowth.INSTANCE, 1);
                for (int index = 0; index < totals.length; index++) {
                    PillDose.Granted item = given.get(index);
                    totals[index] += item.granted();
                    if (dose == 0) {
                        context.assertTrue(Math.abs(item.granted() - item.growth().amount()) < EPSILON,
                                id + " 第一颗没给足：" + item);
                    }
                }
                body = body.toBuilder().putAllAddonProgress(activity.getProgressMap()).build();
            }
            for (int index = 0; index < totals.length; index++) {
                PillGrowth growth = recipe.growth().get(index);
                String each = written(growth.target(), growth.amount());
                String most = written(growth.target(), totals[index]);
                context.assertTrue(text.contains(" " + each) && text.contains("最多累计增加 " + most),
                        id + " 图鉴写的和吃到的不一样，该有 " + each + "、" + most + "：" + text);
            }
        }
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest
    public void guideMergesPairedAndWholeBodyTargets(GameTestHelper context) {
        // 全身、两臂写总称，左右成对写「两侧」，数值不同的分两句。
        JsonObject chinese = language("zh_cn");
        assertEffects(context, chinese, "jingang", List.of("每颗永久增加全身各部位的硬度（挨打少受伤），\n"
                + "每处 0.2 点，靠这种丹每处最多累计增加 1 点"));
        assertEffects(context, chinese, "yangxin", List.of("每颗永久增加心脏的疲劳恢复速度 2%，\n靠这种丹最多累计增加 20%"));
        assertEffects(context, chinese, "tiebi", List.of("每颗永久增加两臂肌肉的力量，\n每处 1%，靠这种丹每处最多累计增加 10%"));
        context.assertTrue(PillTexts.effects(recipe(context, "houji")).size() == 2, "厚肌丹两种数值该分两句");
        context.succeed();
    }

    @GameTest
    public void timedEffectsAreWrittenFromTheFormula(GameTestHelper context) {
        // 药效那几句的数字也从丹方来；清浊丹写明不留丹毒。
        JsonObject chinese = language("zh_cn");
        assertEffects(context, chinese, "zhixue", List.of("服后 120 秒内，\n全身各部位的自然回血速度变为 1.5 倍；\n"
                + "血量归零和正在接骨的部位不回血"));
        assertEffects(context, chinese, "bigu", List.of("立刻恢复 4 点饱食度和 2 点饱和度",
                "服后 1200 秒内，\n走路、奔跑、跳跃、攻击的饥饿消耗\n降到平时的 50%；自然回血消耗的饱食度不变"));
        assertEffects(context, chinese, "huayu", List.of("服后 60 秒内，\n全身肌肉、皮肤的损伤逐渐修复，\n"
                + "每处共恢复血量上限的 10%；血量归零的不恢复"));
        assertEffects(context, chinese, "biqi", List.of("服后 180 秒内，\n水下能憋气的时间变为平时的 3 倍"));
        String none = say(PillTexts.toxin(recipe(context, "qingzhuo")), chinese);
        context.assertTrue(none.equals("服后不留丹毒"), "清浊丹的丹毒写成了：" + none);
        context.succeed();
    }

    @GameTest
    public void everyBundledPillCanBeBrewed(GameTestHelper context) {
        // 照丹方守火、在时窗正中投料、付足温养真元，每一种都要出丹而不是丹渣。
        for (String id : PillOrder.IDS) {
            PillRecipe recipe = recipe(context, id);
            var furnace = new PillFurnace(recipe);
            recipe.primaries().forEach(item -> feed(context, furnace, item));
            context.assertTrue(furnace.ignite().accepted(), id + " 起不了火");
            run(furnace, recipe, PillStage.GENTLE_FIRE, 0, recipe.stages().get(PillStage.GENTLE_FIRE).seconds());
            double accessory = middle(recipe.accessoryWindow());
            double catalyst = middle(recipe.catalystWindow());
            context.assertTrue(accessory < catalyst, id + " 的引药时窗该在辅药后面");
            run(furnace, recipe, PillStage.STRONG_FIRE, 0, accessory);
            feed(context, furnace, recipe.accessory());
            run(furnace, recipe, PillStage.STRONG_FIRE, accessory, catalyst);
            feed(context, furnace, recipe.catalyst());
            run(furnace, recipe, PillStage.STRONG_FIRE, catalyst, recipe.stages().get(PillStage.STRONG_FIRE).seconds());
            context.assertTrue(furnace.seal().accepted(), id + " 封不了炉：" + furnace.state());
            run(furnace, recipe, PillStage.TEMPERING, 0, recipe.stages().get(PillStage.TEMPERING).seconds());
            PillFurnace.Outcome outcome = furnace.open(0);
            context.assertTrue(!outcome.dross() && outcome.count() > 0, id + " 照方炼还是丹渣：" + outcome);
        }
        context.succeed();
    }

    @GameTest
    public void ingredientsExistAndTextsAreTranslated(GameTestHelper context) {
        // 用料都是注册过的物品；名字、介绍、图鉴各句在两种语言里都有。
        for (String code : LANGUAGES) {
            JsonObject language = language(code);
            for (String id : PillOrder.IDS) {
                PillRecipe recipe = recipe(context, id);
                Set<String> keys = new HashSet<>(Set.of(PillItem.NAME_PREFIX + id,
                        PillItem.NAME_PREFIX + id + ".description"));
                PillTexts.effects(recipe).forEach(line -> keys.addAll(BrewingTestPlayers.translationKeys(line)));
                for (Component line : List.of(PillTexts.furnace(recipe), PillTexts.toxin(recipe),
                        PillTexts.sources(recipe), PillGuide.toxinRule())) {
                    keys.addAll(BrewingTestPlayers.translationKeys(line));
                }
                // 状态效果的名字是原版的，不在本仓语言文件里。
                keys.removeIf(key -> language.has(key) || key.startsWith("effect.minecraft."));
                context.assertTrue(keys.isEmpty(), code + " 的 " + id + " 缺文字：" + keys);
                var items = new HashSet<>(recipe.primaries());
                items.add(recipe.accessory());
                items.add(recipe.catalyst());
                items.removeIf(item -> BuiltInRegistries.ITEM.containsKey(Identifier.parse(item)));
                context.assertTrue(items.isEmpty(), id + " 的用料没有注册：" + items);
            }
        }
        context.succeed();
    }

    @GameTest
    public void guideButtonOpensAPageListingEveryPill(GameTestHelper context) {
        // 图鉴页「丹药」按钮的动作由服务端接住，页里每种丹一行，没学会的也在。
        ServerPlayer player = BrewingTestPlayers.create(context);
        Dialog page = PillGuide.page(player);
        List<String> listed = page.common().body().stream().filter(ItemBody.class::isInstance)
                .map(body -> ((ItemBody) body).item().get(AlchemyRegistry.PILL_RECIPE)).toList();
        context.assertTrue(listed.containsAll(PillOrder.IDS), "图鉴漏了丹：" + listed);
        context.assertTrue(listed.subList(0, PillOrder.IDS.size()).equals(PillOrder.IDS), "图鉴次序不对：" + listed);
        context.assertTrue(PillGuide.clicked(player,
                new ServerboundCustomClickActionPacket(PillGuide.ACTION, Optional.empty())), "「丹药」按钮没接住");
        context.assertFalse(PillGuide.clicked(player, new ServerboundCustomClickActionPacket(
                Identifier.withDefaultNamespace("other"), Optional.empty())), "别的按钮也被接走了");
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest
    public void tooltipNotesMatchTheGuide(GameTestHelper context) {
        // 丹丸和丹方的悬浮说明第一段就是图鉴那几句。
        MinecraftServer server = context.getLevel().getServer();
        var notes = PillNotes.notes(server);
        for (String id : PillOrder.IDS) {
            List<Component> effects = PillTexts.effects(recipe(context, id));
            for (ItemStack stack : List.of(PillItem.create(id, BrewQuality.COMMON, 1), PillScrollItem.stack(id))) {
                List<Component> lines = PillNotes.of(stack, notes);
                context.assertTrue(lines.size() > effects.size() && lines.subList(0, effects.size()).equals(effects),
                        id + " 的悬浮说明和图鉴不一样：" + lines);
            }
        }
        context.assertTrue(PillNotes.of(PillItem.create("no_such_pill", BrewQuality.COMMON, 1), notes).isEmpty(),
                "认不出的丹也写了功效");
        context.succeed();
    }

    @GameTest
    public void swampHutChestDropsOnlyItsOwnFormulas(GameTestHelper context) {
        // 沼泽小屋箱子只出写了这处来路的丹方；三种高级 Boss 的来路里有三张大丹和回元丹。
        ServerLevel level = context.getLevel();
        List<String> expected = PillLoot.recipes(level.getServer(), PillSource.WITCH_HUT);
        var table = level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,
                Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, "chests/witch_hut")));
        var params = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, context.absoluteVec(Vec3.ZERO))
                .create(LootContextParamSets.CHEST);
        Set<String> found = new HashSet<>();
        for (long seed = 0; seed < LOOT_ROLLS; seed++) {
            for (ItemStack stack : table.getRandomItems(params, seed)) {
                if (stack.is(AlchemyRegistry.PILL_SCROLL)) {
                    found.add(stack.get(AlchemyRegistry.PILL_RECIPE));
                }
            }
        }
        context.assertTrue(found.equals(Set.copyOf(expected)), "小屋箱子该出 " + expected + "，实际 " + found);
        context.assertTrue(PillLoot.recipes(level.getServer(), PillSource.BOSS)
                .equals(List.of("longxiang", "dapeiyuan", "jingang", "huiyuan")), "高级 Boss 掉的丹方不对");
        context.succeed();
    }

    private static void assertEffects(GameTestHelper context, JsonObject language, String id, List<String> expected) {
        List<String> lines = PillTexts.effects(recipe(context, id)).stream().map(line -> say(line, language)).toList();
        context.assertTrue(lines.equals(expected), id + " 的功效写成了：" + lines);
    }

    private static PillRecipe recipe(GameTestHelper context, String id) {
        return PillRecipes.find(context.getLevel().getServer(), id)
                .orElseThrow(() -> new IllegalStateException("丹方没读进来：" + id));
    }

    private static void feed(GameTestHelper context, PillFurnace furnace, String item) {
        context.assertTrue(furnace.feed(IngredientBatch.raw(item)).accepted(),
                furnace.recipe().id() + " 投不进 " + item + "：" + furnace.state());
    }

    private static void run(PillFurnace furnace, PillRecipe recipe, PillStage stage, double from, double to) {
        HeatBand band = recipe.stages().get(stage).heat();
        double target = (band.minimumDegrees() + band.maximumDegrees()) / 2;
        for (double second = from; second < to; second += 0.5) {
            furnace.tick(0.5, target, 1);
        }
    }

    private static double middle(TimingWindow window) {
        return Math.floor((window.startSeconds() + window.endSeconds()) / 2);
    }

    private static String written(PillGrowth.Target target, double value) {
        boolean points = target instanceof PillGrowth.PartHp || target instanceof PillGrowth.PartHardness;
        return points ? PillTexts.number(value) + " 点" : PillTexts.number(value * 100) + "%";
    }

    /** 服务端没有本仓的语言表，这里照语言文件把一句拼出来。 */
    private static String say(Component text, JsonObject language) {
        var said = new StringBuilder();
        if (text.getContents() instanceof TranslatableContents translatable) {
            String key = translatable.getKey();
            String pattern = language.has(key) ? language.get(key).getAsString() : key;
            Object[] args = new Object[translatable.getArgs().length];
            for (int index = 0; index < args.length; index++) {
                Object arg = translatable.getArgs()[index];
                args[index] = arg instanceof Component nested ? say(nested, language) : String.valueOf(arg);
            }
            said.append(String.format(pattern, args));
        } else if (text.getContents() instanceof PlainTextContents plain) {
            said.append(plain.text());
        }
        text.getSiblings().forEach(sibling -> said.append(say(sibling, language)));
        return said.toString();
    }

    private static JsonObject language(String code) {
        String path = "/assets/" + BrewingFabric.MOD_ID + "/lang/" + code + ".json";
        try (Reader reader = new InputStreamReader(PillTexts.class.getResourceAsStream(path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException failure) {
            throw new IllegalStateException("读不了语言文件 " + path, failure);
        }
    }
}
