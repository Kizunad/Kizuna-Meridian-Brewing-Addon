package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.BrewQinggongSettings;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.BrewRecipes;
import dev.kizuna.meridian.brewing.server.BrewUse;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.qinggong.QinggongEffects;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** 轻身散：有药方、喝下得「轻功」状态、时长按品质读配置、再喝只刷新到更长的那个。 */
public final class BrewingQinggongGameTest {
    private static final int TIMEOUT = 100;
    private static final int TICKS_PER_SECOND = 20;
    private static final double FINE_SECONDS = 180;
    private static final double POOR_SECONDS = 60;

    @GameTest(maxTicks = TIMEOUT)
    public void qinggongPowderHasARecipeAndAPotion(GameTestHelper context) {
        // 药方表里有轻身散，药水登记里也有它，且只能喝。
        context.assertTrue(BrewRecipes.all().containsKey(BrewKind.QINGGONG_POWDER), "轻身散没有药方");
        context.assertTrue(BrewingPotions.potion(BrewKind.QINGGONG_POWDER) != null, "轻身散没有登记药水");
        context.assertTrue(BrewKind.QINGGONG_POWDER.supports(BrewUse.DRINK)
                && !BrewKind.QINGGONG_POWDER.supports(BrewUse.SPLASH), "轻身散应当只能喝");
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void drinkingGivesQinggongForTheConfiguredSeconds(GameTestHelper context) {
        // 喝一份良品：得到轻功状态，剩余 tick 数等于配置秒数。
        ServerPlayer player = BrewingTestPlayers.create(context);
        context.assertTrue(!player.hasEffect(QinggongEffects.qinggong()), "喝之前就有轻功状态");
        drink(player, BrewQuality.FINE);
        var effect = player.getEffect(QinggongEffects.qinggong());
        context.assertTrue(effect != null, "喝下轻身散没有得到轻功状态");
        context.assertTrue(effect.getDuration() == (int) (FINE_SECONDS * TICKS_PER_SECOND),
                "轻功时长不对：" + effect.getDuration());
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void aWeakerSecondDoseDoesNotShortenTheEffect(GameTestHelper context) {
        // 已有一段长的，再喝次一档的不缩短它。
        ServerPlayer player = BrewingTestPlayers.create(context);
        drink(player, BrewQuality.FINE);
        drink(player, BrewQuality.POOR);
        var effect = player.getEffect(QinggongEffects.qinggong());
        context.assertTrue(effect.getDuration() > (int) (POOR_SECONDS * TICKS_PER_SECOND),
                "再喝次一档把时长缩短了：" + effect.getDuration());
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void missingConfigKeysAreReportedInLatestLog(GameTestHelper context) throws IOException {
        // 运营方事后翻的是 latest.log；文件名每次不同，认得出是这一次写的。
        Path old = Files.createTempDirectory("meridian-brewing-log")
                .resolve("old-" + UUID.randomUUID() + ".properties");
        Files.writeString(old, "", StandardCharsets.UTF_8);

        BrewQinggongSettings.load(old);

        Path latest = FabricLoader.getInstance().getGameDir().resolve("logs/latest.log");
        String fileName = old.getFileName().toString();
        boolean listed = Files.readAllLines(latest, StandardCharsets.UTF_8).stream()
                .anyMatch(line -> line.contains(fileName) && line.contains("qinggong.duration_seconds."));
        context.assertTrue(listed, "缺键提示没有写进 " + latest);
        context.succeed();
    }

    private static void drink(ServerPlayer player, BrewQuality quality) {
        // 与真喝同一入口：用药事件最终落到 BrewBodyEffects.apply。
        BrewBodyEffects.apply(player, new BrewBodyEffects.Application(
                BrewKind.QINGGONG_POWDER, quality, BrewUse.DRINK, Vec3.ZERO, player));
    }
}
