package dev.kizuna.meridian.brewing.fabric;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kizuna.meridian.brewing.server.BrewCauldron;
import dev.kizuna.meridian.brewing.server.BrewCauldronState;
import dev.kizuna.meridian.brewing.server.FireKind;
import dev.kizuna.meridian.brewing.server.IngredientSlot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * 整座放下的药炉给客户端看的样子。料、水、余燃都存在 {@link FurnaceRegister} 里，这里只抄一份画面要用的，
 * 一秒抄一次，变了才发。
 */
public final class MedicineFurnaceBlockEntity extends BlockEntity {
    private static final String KEY = "look";
    /** 还没放主料的清水。 */
    private static final int WATER = 0x3F76E4;
    private static final int PRIME = 31;
    /** 汤温到这里开始冒泡、冒热气，到下一个数滚开（摄氏度）。 */
    static final int STEAMING = 50;
    private static final int BOILING = 90;
    /** 隔几刻冒一缕热气。 */
    private static final int STEAM_EVERY = 10;
    private static final int BOIL_EVERY = 4;
    private static final double STEAM_RISE = 0.02;

    /**
     * @param water 锅里的水占装满的几分之几，0 是干的
     * @param colour 汤的颜色
     * @param soulFire 烧的是不是阴火
     * @param grade 火档，0 是没烧
     * @param brewing 正熬着
     * @param scorched 烧焦了
     * @param temperature 汤温（摄氏度），看冒不冒热气、滚不滚
     * @param handled 锅里收过、舀走多少东西的记号；一变就是有人动过锅，长勺搅一圈
     */
    public record Look(float water, int colour, boolean soulFire, int grade, boolean brewing, boolean scorched,
                       int temperature, int handled) {
        static final Look COLD = new Look(0, WATER, false, 0, false, false, 0, 0);
        static final Codec<Look> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.FLOAT.fieldOf("water").forGetter(Look::water),
                Codec.INT.fieldOf("colour").forGetter(Look::colour),
                Codec.BOOL.fieldOf("soul_fire").forGetter(Look::soulFire),
                Codec.INT.fieldOf("grade").forGetter(Look::grade),
                Codec.BOOL.fieldOf("brewing").forGetter(Look::brewing),
                Codec.BOOL.fieldOf("scorched").forGetter(Look::scorched),
                Codec.INT.fieldOf("temperature").forGetter(Look::temperature),
                Codec.INT.fieldOf("handled").forGetter(Look::handled)
        ).apply(instance, Look::new));

        static Look of(FurnacePorts ports) {
            var batch = ports.batch();
            var pot = batch.cauldron;
            float water = Math.min(1, pot.waterUnits() / (float) batch.vessel.waterCapacity());
            int colour = pot.recipe().map(recipe -> BrewCastParticles.rgb(recipe.kind())).orElse(WATER);
            return new Look(water, colour, batch.fire == FireKind.SOUL_FIRE, ports.grade(),
                    pot.state() == BrewCauldronState.BREWING, pot.state() == BrewCauldronState.SCORCHED,
                    (int) Math.round(pot.temperature()), handled(pot));
        }

        private static int handled(BrewCauldron pot) {
            // 只要能看出变没变就行，不拿来算数。
            int mark = pot.waterUnits() * PRIME + pot.remainingBottles();
            for (IngredientSlot slot : IngredientSlot.values()) {
                mark = mark * PRIME + pot.needed(slot);
            }
            return mark;
        }
    }

    private Look look = Look.COLD;
    /** 客户端：长勺从哪一刻起搅，还没搅过就是很久以前。 */
    private long stirred = Long.MIN_VALUE / 2;

    MedicineFurnaceBlockEntity(BlockPos pos, BlockState state) {
        super(MedicineFurnaces.entity, pos, state);
    }

    /** 渲染器照着画的炉况。 */
    public Look look() {
        return look;
    }

    /** 长勺已经搅了几刻；没在搅的话是个很大的数。 */
    double stirring(double now) {
        return now - stirred;
    }

    static <T extends BlockEntity> BlockEntityTicker<T> steam(Level level, BlockEntityType<T> type) {
        // 只有客户端要冒热气；料和火由炉登记每秒推进。
        if (!level.isClientSide() || type != MedicineFurnaces.entity) {
            return null;
        }
        return (world, pos, state, entity) -> {
            if (entity instanceof MedicineFurnaceBlockEntity furnace) {
                furnace.steam(world);
            }
        };
    }

    private void steam(Level world) {
        // 汤热了从汤面往上冒，滚开以后冒得密。
        if (look.water() <= 0 || look.temperature() < STEAMING
                || world.getGameTime() % (look.temperature() >= BOILING ? BOIL_EVERY : STEAM_EVERY) != 0) {
            return;
        }
        MedicineFurnaceLook.of(this, 0).ifPresent(shown -> {
            var random = world.getRandom();
            double turn = random.nextDouble() * 2 * Math.PI;
            double out = shown.steam() * Math.sqrt(random.nextDouble());
            world.addParticle(ParticleTypes.WHITE_SMOKE, shown.surface().x + Math.cos(turn) * out, shown.surface().y,
                    shown.surface().z + Math.sin(turn) * out, 0, STEAM_RISE, 0);
        });
    }

    /** 用方块搭的药炉没有这种方块实体，什么也不做。 */
    static void show(FurnacePorts ports) {
        if (ports.level().getBlockEntity(ports.anchor()) instanceof MedicineFurnaceBlockEntity furnace) {
            furnace.show(ports.level(), Look.of(ports));
        }
    }

    private void show(ServerLevel level, Look now) {
        if (!now.equals(look)) {
            look = now;
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.store(KEY, Look.CODEC, look);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        Look before = look;
        look = input.read(KEY, Look.CODEC).orElse(Look.COLD);
        if (level != null && level.isClientSide() && before.handled() != look.handled()) {
            // 刚走进来、区块刚到时还没有 level，不算有人动过锅。
            stirred = level.getGameTime();
        }
    }
}
