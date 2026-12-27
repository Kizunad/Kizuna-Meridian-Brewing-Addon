package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.alchemy.HumanPillGrowth;
import dev.kizuna.meridian.brewing.fabric.alchemy.PillRecipes;
import dev.kizuna.meridian.brewing.server.BrewElixirSettings;
import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.alchemy.PillDose;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;

/**
 * 服一颗丹：按丹方给永久成长（记进 Human 的成长账，来源记丹）和药效（{@link PillBoons}），
 * 再挂上丹方那一行的丹毒，丹毒和丹露共用。服之前这一行已有丹毒，这一颗的成长和药效按丹露同一条再服折数打折；丹毒到顶，这一颗白吃。
 * 部位血量这类要同步上限的成长不在这里交：Human 每分钟自己结算一次成长账并同步部位上限。
 */
final class PillEating {
    private static final int TICKS_PER_SECOND = 20;
    private static final String MESSAGE = "message.meridian_brewing.alchemy.eat.";

    private PillEating() {
    }

    /** 吃下去了返回 true（丹要扣掉）；丹方不认得、身体暂停或眼下吃不得时不吃，返回 false，丹留在手里。 */
    static boolean eat(ServerPlayer player, ItemStack stack) {
        Optional<PillRecipe> found = PillItem.recipeId(stack)
                .flatMap(id -> PillRecipes.find(player.level().getServer(), id));
        if (found.isEmpty()) {
            say(player, "unknown");
            return false;
        }
        BrewBodyHost.Observation observed = BrewBodyHost.observe(player);
        if (observed.found().isEmpty()) {
            player.sendOverlayMessage(Component.translatable("message.meridian_brewing.alchemy.body_paused"));
            return false;
        }
        PillRecipe recipe = found.get();
        Optional<String> refusal = PillBoons.refusal(player, recipe);
        if (refusal.isPresent()) {
            say(player, refusal.get());
            return false;
        }
        BrewBodyHost.Binding binding = observed.found().get();
        BrewElixirSettings settings = BrewElixirs.settings();
        Holder<MobEffect> toxin = BrewingEffects.status(toxinKind(recipe));
        // 不留丹毒的丹（清浊丹）不看也不加丹毒。
        int before = recipe.toxinLevels() == 0 ? 0 : BrewElixirs.level(player, toxin);
        double factor = settings.toxinFactor(before);

        var activity = BodyActivity.newBuilder();
        List<PillDose.Granted> granted = PillDose.take(recipe, binding.body(), activity,
                HumanPillGrowth.INSTANCE, factor);
        double total = granted.stream().mapToDouble(PillDose.Granted::granted).sum();
        if (activity.getProgressCount() > 0) {
            BrewBodyHost.activity(binding, activity.build());
        }
        PillBoons.take(player, recipe, factor);
        if (recipe.toxinLevels() > 0) {
            leaveToxin(player, toxin, before, recipe.toxinLevels());
        }
        say(player, outcome(before, factor, total > 0 || !recipe.effects().isEmpty()));
        return true;
    }

    private static void leaveToxin(ServerPlayer player, Holder<MobEffect> toxin, int before, int levels) {
        BrewElixirSettings settings = BrewElixirs.settings();
        int after = before;
        for (int level = 0; level < levels; level++) {
            after = settings.nextToxinLevel(after);
        }
        int ticks = (int) Math.round(settings.toxinSeconds() * TICKS_PER_SECOND);
        player.removeEffect(toxin);
        player.addEffect(new MobEffectInstance(toxin, ticks, after - 1, false /* ambient */,
                false /* showParticles */, true /* showIcon */));
    }

    /** 丹方的丹毒写的是五行里的一行，对上那一行丹露的丹毒。 */
    static BrewKind toxinKind(PillRecipe recipe) {
        for (BrewKind kind : BrewKind.values()) {
            if (kind.elixirElement().filter(recipe.toxinElement()::equals).isPresent()) {
                return kind;
            }
        }
        throw new IllegalStateException("丹方的丹毒对不上任何一行：" + recipe.toxinElement());
    }

    private static String outcome(int before, double factor, boolean gained) {
        // 动作栏说一句：丹毒到顶白吃、这张丹方已经吃到头、打了折、足量。
        if (factor <= 0) {
            return "spent";
        }
        if (!gained) {
            return "capped";
        }
        return before > 0 ? "dulled" : "taken";
    }

    private static void say(ServerPlayer player, String key) {
        player.sendOverlayMessage(Component.translatable(MESSAGE + key));
    }
}
