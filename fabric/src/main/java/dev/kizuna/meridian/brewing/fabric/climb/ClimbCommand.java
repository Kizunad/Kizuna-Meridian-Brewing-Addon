package dev.kizuna.meridian.brewing.fabric.climb;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.kizuna.meridian.fabric.MeridianCommands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.animal.golem.CopperGolem;

/** 调试：让一只铜傀儡贴面爬到指定格、停一秒再原路方向下来；不带坐标时报当前状态。 */
public final class ClimbCommand {
    private ClimbCommand() {
    }

    public static void register() {
        // 原版单实体选择器、方块坐标都保留各自的补全。
        MeridianCommands.register(MeridianCommands.Branch.DEBUG, "copper_climb", MeridianCommands.GAMEMASTER,
                (node, context) -> {
                    var golem = Commands.argument("golem", EntityArgument.entity());
                    var target = Commands.argument("target", BlockPosArgument.blockPos());
                    node.then(golem.executes(ClimbCommand::status).then(target.executes(ClimbCommand::start)));
                });
    }

    private static int start(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        if (EntityArgument.getEntity(command, "golem") instanceof CopperGolem golem) {
            var target = BlockPosArgument.getBlockPos(command, "target");
            return show(command, CopperClimb.of(golem).roundTrip(golem, target));
        }
        return 0;
    }

    private static int status(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        if (EntityArgument.getEntity(command, "golem") instanceof CopperGolem golem) {
            return show(command, CopperClimb.of(golem).status());
        }
        return 0;
    }

    private static int show(CommandContext<CommandSourceStack> command, CopperClimb.Status status) {
        // 调试输出照实写状态名。
        command.getSource().sendSuccess(() -> Component.literal(status.name()), false /* broadcastToOps */);
        return status.failed() ? 0 : 1;
    }
}
